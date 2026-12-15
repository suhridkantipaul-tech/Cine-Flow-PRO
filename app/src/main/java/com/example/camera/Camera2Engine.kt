package com.example.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.camera2.params.TonemapCurve
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
import android.util.Rational
import android.util.Size
import android.view.Surface
import com.example.core.model.CameraCapabilities
import com.example.core.model.ColorProfileMode
import com.example.core.model.ManualCameraSettings
import com.example.core.model.RecordingConfig
import com.example.core.model.StabilizationMode
import java.util.concurrent.Executors
import kotlin.math.ln
import kotlin.math.pow

class Camera2Engine(
    private val context: Context,
    private val onAnalysisImage: (Image, Int, Boolean) -> Unit,
    private val onPhotoCaptured: (ByteArray) -> Unit,
    private val onCameraError: (String) -> Unit
) {
    companion object {
        private const val TAG = "Camera2Engine"
        private val IDENTITY_COLOR_TRANSFORM = ColorSpaceTransform(
            arrayOf(
                Rational(1, 1), Rational(0, 1), Rational(0, 1),
                Rational(0, 1), Rational(1, 1), Rational(0, 1),
                Rational(0, 1), Rational(0, 1), Rational(1, 1)
            )
        )
    }

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var analysisImageReader: ImageReader? = null
    private var photoImageReader: ImageReader? = null

    private var activeCameraId: String = "0"
    private var activeCharacteristics: CameraCharacteristics? = null
    private var activeCapabilities: CameraCapabilities = CameraCapabilities()
    private var manualSettings: ManualCameraSettings = ManualCameraSettings()
    private var recordingConfig: RecordingConfig = RecordingConfig()
    private var portraitAnalysisEnabled: Boolean = false
    private var sensorOrientation: Int = 90
    private var activePreviewSize: Size = Size(1920, 1080)

    @Volatile
    private var isStarting = false

    fun getSensorOrientation(): Int = sensorOrientation
    fun getActivePreviewSize(): Size = activePreviewSize

    private fun ensureBackgroundThread() {
        if (cameraThread == null) {
            cameraThread = HandlerThread("CineCamera2Thread").apply { start() }
            cameraHandler = Handler(cameraThread!!.looper)
        }
    }

    @SuppressLint("MissingPermission")
    fun openCamera(
        cameraId: String,
        capabilities: CameraCapabilities,
        surfaceTexture: SurfaceTexture,
        previewSize: Size,
        photoSize: Size,
        enablePortraitAnalysis: Boolean,
        initialManualSettings: ManualCameraSettings,
        initialRecordingConfig: RecordingConfig
    ) {
        if (isStarting) return
        isStarting = true
        closeCameraInternal(keepThread = true)
        ensureBackgroundThread()

        activeCameraId = cameraId
        activeCapabilities = capabilities
        activePreviewSize = previewSize
        portraitAnalysisEnabled = enablePortraitAnalysis
        manualSettings = initialManualSettings
        recordingConfig = initialRecordingConfig

        runCatching {
            val chars = cameraManager.getCameraCharacteristics(cameraId)
            activeCharacteristics = chars
            sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90

            surfaceTexture.setDefaultBufferSize(previewSize.width, previewSize.height)
            previewSurface = Surface(surfaceTexture)

            if (enablePortraitAnalysis) {
                analysisImageReader = ImageReader.newInstance(480, 360, ImageFormat.YUV_420_888, 2).apply {
                    setOnImageAvailableListener({ reader ->
                        val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                        try {
                            onAnalysisImage(image, sensorOrientation, capabilities.isFrontFacing)
                        } finally {
                            image.close()
                        }
                    }, cameraHandler)
                }
            }

            photoImageReader = ImageReader.newInstance(photoSize.width, photoSize.height, ImageFormat.JPEG, 2).apply {
                setOnImageAvailableListener({ reader ->
                    val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                    try {
                        val buffer = image.planes[0].buffer
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)
                        onPhotoCaptured(bytes)
                    } finally {
                        image.close()
                    }
                }, cameraHandler)
            }

            cameraManager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    isStarting = false
                    cameraDevice = camera
                    createCaptureSession(camera)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    isStarting = false
                    camera.close()
                    cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    isStarting = false
                    camera.close()
                    cameraDevice = null
                    onCameraError("Camera2 hardware error ($error)")
                }
            }, cameraHandler)
        }.onFailure { err ->
            isStarting = false
            Log.e(TAG, "Failed opening camera", err)
            onCameraError(err.message ?: "Unable to open camera hardware")
        }
    }

    private fun createCaptureSession(camera: CameraDevice) {
        val preview = previewSurface ?: return
        val targets = mutableListOf(preview)
        analysisImageReader?.surface?.let { targets.add(it) }
        photoImageReader?.surface?.let { targets.add(it) }

        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (cameraDevice == null) return
                captureSession = session
                applyRepeatingRequest()
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                onCameraError("Camera2 capture session configuration failed for ${recordingConfig.resolution.label} @ ${recordingConfig.fps}fps")
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val outputConfigs = targets.map { OutputConfiguration(it) }
            val sessionConfig = SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR,
                outputConfigs,
                Executors.newSingleThreadExecutor(),
                callback
            )
            camera.createCaptureSession(sessionConfig)
        } else {
            @Suppress("DEPRECATION")
            camera.createCaptureSession(targets, callback, cameraHandler)
        }
    }

    fun updateSettings(
        manual: ManualCameraSettings,
        config: RecordingConfig
    ) {
        this.manualSettings = manual
        this.recordingConfig = config
        applyRepeatingRequest()
    }

    fun triggerTapToFocus(normalizedX: Float, normalizedY: Float) {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val chars = activeCharacteristics ?: return
        val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return

        val cx = (normalizedX.coerceIn(0f, 1f) * activeArray.width()).toInt()
        val cy = (normalizedY.coerceIn(0f, 1f) * activeArray.height()).toInt()
        val halfW = (activeArray.width() * 0.08f).toInt().coerceAtLeast(32)
        val halfH = (activeArray.height() * 0.08f).toInt().coerceAtLeast(32)

        val focusRect = Rect(
            (cx - halfW).coerceIn(0, activeArray.width() - 1),
            (cy - halfH).coerceIn(0, activeArray.height() - 1),
            (cx + halfW).coerceIn(1, activeArray.width()),
            (cy + halfH).coerceIn(1, activeArray.height())
        )
        val meteringRect = MeteringRectangle(focusRect, MeteringRectangle.METERING_WEIGHT_MAX - 10)

        runCatching {
            val builder = buildPreviewRequest(camera) ?: return
            if (!manualSettings.isManualFocus) {
                builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(meteringRect))
                builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
            }
            if (!manualSettings.isManualShutter && !manualSettings.isManualIso) {
                builder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(meteringRect))
            }
            session.capture(builder.build(), null, cameraHandler)
            applyRepeatingRequest()
        }
    }

    fun captureStillPhoto() {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val photoSurface = photoImageReader?.surface ?: return

        runCatching {
            val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
            builder.addTarget(photoSurface)
            configureCommonCaptureParameters(builder)
            session.capture(builder.build(), null, cameraHandler)
        }.onFailure { err ->
            onCameraError("Photo capture failed: ${err.message}")
        }
    }

    private fun applyRepeatingRequest() {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        runCatching {
            val builder = buildPreviewRequest(camera) ?: return
            session.setRepeatingRequest(builder.build(), null, cameraHandler)
        }.onFailure { err ->
            Log.e(TAG, "Repeating request failed", err)
        }
    }

    private fun buildPreviewRequest(camera: CameraDevice): CaptureRequest.Builder? {
        val preview = previewSurface ?: return null
        val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
        builder.addTarget(preview)
        analysisImageReader?.surface?.let { builder.addTarget(it) }
        configureCommonCaptureParameters(builder)
        return builder
    }

    private fun configureCommonCaptureParameters(builder: CaptureRequest.Builder) {
        val caps = activeCapabilities
        val chars = activeCharacteristics

        // Target FPS range
        val targetFps = recordingConfig.fps.coerceIn(24, 60)
        val availableFps = chars?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
        val bestRange = availableFps?.firstOrNull { it.lower == targetFps && it.upper == targetFps }
            ?: availableFps?.filter { it.upper == targetFps }?.maxByOrNull { it.lower }
            ?: Range(targetFps.coerceAtMost(30), targetFps)
        builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, bestRange)

        // Exposure / ISO / Shutter
        if ((manualSettings.isManualIso || manualSettings.isManualShutter) && caps.hasManualSensor) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            val iso = caps.isoRange?.let { manualSettings.iso.coerceIn(it.first, it.last) } ?: manualSettings.iso
            val shutter = caps.exposureTimeRangeNs?.let { manualSettings.shutterSpeedNs.coerceIn(it.first, it.last) }
                ?: manualSettings.shutterSpeedNs
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, iso)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, shutter)
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            val ev = manualSettings.exposureCompensationIndex.coerceIn(
                caps.exposureCompRange.first,
                caps.exposureCompRange.last
            )
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, ev)
        }

        // Focus
        if (manualSettings.isManualFocus && caps.supportsManualFocus) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            val diopters = (manualSettings.focusDistanceNormalized.coerceIn(0f, 1f)) * caps.minFocusDistanceDiopters
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, diopters)
        } else {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        }

        // White balance
        if (manualSettings.isManualWhiteBalance && caps.supportsManualWhiteBalance) {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            builder.set(CaptureRequest.COLOR_CORRECTION_TRANSFORM, IDENTITY_COLOR_TRANSFORM)
            builder.set(CaptureRequest.COLOR_CORRECTION_GAINS, kelvinToRggb(manualSettings.whiteBalanceKelvin))
        } else {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
        }

        // Zoom
        val zoom = manualSettings.zoomRatio.coerceIn(caps.minZoom, caps.maxZoom)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom)
        } else if (zoom > 1f) {
            val activeArray = chars?.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            if (activeArray != null) {
                val cropW = (activeArray.width() / zoom).toInt()
                val cropH = (activeArray.height() / zoom).toInt()
                val left = (activeArray.width() - cropW) / 2
                val top = (activeArray.height() - cropH) / 2
                builder.set(CaptureRequest.SCALER_CROP_REGION, Rect(left, top, left + cropW, top + cropH))
            }
        }

        // Stabilization
        when (recordingConfig.stabilization) {
            StabilizationMode.OFF -> {
                builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                if (caps.supportsOis) {
                    builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
                }
            }
            StabilizationMode.EIS -> {
                if (caps.supportsEis) {
                    builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)
                }
                if (caps.supportsOis) {
                    builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
                }
            }
            StabilizationMode.OIS -> {
                builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                if (caps.supportsOis) {
                    builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)
                }
            }
            StabilizationMode.HYBRID -> {
                if (caps.supportsEis) {
                    builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)
                }
                if (caps.supportsOis) {
                    builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)
                }
            }
        }

        // Flat/Log Hardware ToneMap Curve for real highlight & shadow dynamic range preservation
        if (recordingConfig.colorProfile == ColorProfileMode.FLAT_LOG && caps.supportsTonemapCurve) {
            builder.set(CaptureRequest.TONEMAP_MODE, CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE)
            builder.set(CaptureRequest.TONEMAP_CURVE, buildFlatLogTonemapCurve())
            builder.set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_OFF)
        } else {
            builder.set(CaptureRequest.TONEMAP_MODE, CaptureRequest.TONEMAP_MODE_FAST)
        }
    }

    /**
     * Genuine logarithmic dynamic-range preservation curve (lifts deep shadows and rolls off highlights softly)
     * applied at the ISP Tonemap stage when Camera2 supports TONEMAP_MODE_CONTRAST_CURVE.
     */
    private fun buildFlatLogTonemapCurve(): TonemapCurve {
        val points = 32
        val curve = FloatArray(points * 2)
        val c = 5.5f
        for (i in 0 until points) {
            val x = i / (points - 1f)
            // Log-compressed tone curve: lifts shadows, compresses highlights smoothly
            val y = (ln(1f + c * x) / ln(1f + c)).coerceIn(0f, 1f)
            // Gentle shadow lift + highlight rolloff so 0..1 maps cleanly without clipping
            val mapped = (0.06f + y * 0.88f).coerceIn(0f, 1f)
            curve[i * 2] = x
            curve[i * 2 + 1] = mapped
        }
        return TonemapCurve(curve, curve, curve)
    }

    /**
     * Converts correlated color temperature (2200K - 9500K) to Camera2 RGGB channel gains.
     */
    private fun kelvinToRggb(kelvin: Int): RggbChannelVector {
        val temp = kelvin.coerceIn(2200, 9500) / 100f
        val r: Float
        val g: Float
        val b: Float
        if (temp <= 66f) {
            r = 1.0f
            g = ((99.4708025861f * ln(temp) - 161.1195681661f) / 255f).coerceIn(0.2f, 1.5f)
            b = if (temp <= 19f) 0.1f else ((138.5177312231f * ln(temp - 10f) - 305.0447927307f) / 255f).coerceIn(0.15f, 1.5f)
        } else {
            r = ((329.698727446f * (temp - 60f).pow(-0.1332047592f)) / 255f).coerceIn(0.2f, 1.5f)
            g = ((288.1221695283f * (temp - 60f).pow(-0.0755148492f)) / 255f).coerceIn(0.2f, 1.5f)
            b = 1.0f
        }
        // Invert RGB illuminant to white-balance sensor gains, normalized around Green
        val invR = (g / r).coerceIn(0.5f, 3.5f)
        val invB = (g / b).coerceIn(0.5f, 3.5f)
        return RggbChannelVector(invR, 1.0f, 1.0f, invB)
    }

    fun closeCamera() {
        closeCameraInternal(keepThread = false)
    }

    private fun closeCameraInternal(keepThread: Boolean) {
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { previewSurface?.release() }
        previewSurface = null
        runCatching { analysisImageReader?.close() }
        analysisImageReader = null
        runCatching { photoImageReader?.close() }
        photoImageReader = null

        if (!keepThread) {
            cameraThread?.quitSafely()
            cameraThread = null
            cameraHandler = null
        }
    }
}
