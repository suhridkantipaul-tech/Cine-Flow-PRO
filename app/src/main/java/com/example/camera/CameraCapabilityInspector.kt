package com.example.camera

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.DynamicRangeProfiles
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaRecorder
import android.os.Build
import android.util.Size
import com.example.core.model.CameraCapabilities
import com.example.core.model.ResolutionFpsSupport
import com.example.core.model.VideoResolution
import kotlin.math.roundToInt

class CameraCapabilityInspector(private val context: Context) {

    private val cameraManager: CameraManager by lazy {
        context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    }

    fun findCameraId(preferFront: Boolean): String? {
        val targetFacing = if (preferFront) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }
        return runCatching {
            val ids = cameraManager.cameraIdList
            ids.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.LENS_FACING) == targetFacing
            } ?: ids.firstOrNull()
        }.getOrNull()
    }

    fun inspect(cameraId: String): CameraCapabilities {
        return runCatching {
            val chars = cameraManager.getCameraCharacteristics(cameraId)
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            val isFront = facing == CameraCharacteristics.LENS_FACING_FRONT

            val hwLevel = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
            val hwLabel = when (hwLevel) {
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
                else -> "UNKNOWN"
            }

            val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
            val hasManualSensor = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
            val hasManualPost = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING)
            val supportsRaw = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
            val supportsDepth = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT)

            val isoRangeAndroid = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            val isoRange = isoRangeAndroid?.let { it.lower..it.upper }

            val expRangeAndroid = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            val expRange = expRangeAndroid?.let { it.lower..it.upper }

            val minFocusDist = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
            val supportsManualFocus = minFocusDist > 0f && hwLevel != CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY

            val aeCompRangeAndroid = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
            val aeCompRange = aeCompRangeAndroid?.let { it.lower..it.upper } ?: (0..0)
            val aeStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.33f

            val awbModes = chars.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)?.toList() ?: emptyList()

            var minZoom = 1f
            var maxZoom = 1f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val zoomRange = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                if (zoomRange != null) {
                    minZoom = zoomRange.lower
                    maxZoom = zoomRange.upper
                }
            } else {
                maxZoom = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
            }

            val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
            val supportsOis = oisModes.contains(CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON)

            val eisModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: IntArray(0)
            val supportsEis = eisModes.contains(CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_ON)

            val tonemapModes = chars.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES) ?: IntArray(0)
            val supportsTonemapCurve = tonemapModes.contains(CameraCharacteristics.TONEMAP_MODE_CONTRAST_CURVE)

            var supports10BitHlg = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val has10BitCap = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT)
                val profiles = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
                val supportedProfiles = profiles?.supportedProfiles ?: emptySet()
                supports10BitHlg = has10BitCap && supportedProfiles.contains(DynamicRangeProfiles.HLG10)
            }

            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val videoSizes = map?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
            val fpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.toList().orEmpty()

            val resSupport = VideoResolution.entries.mapNotNull { res ->
                val exactOrLarger = videoSizes.firstOrNull { it.width == res.width && it.height == res.height }
                    ?: videoSizes.firstOrNull { it.width >= res.width && it.height >= res.height }
                if (exactOrLarger == null) {
                    null
                } else {
                    val minFrameDurationNs = map?.getOutputMinFrameDuration(SurfaceTexture::class.java, Size(exactOrLarger.width, exactOrLarger.height)) ?: 0L
                    val maxFpsByDuration = if (minFrameDurationNs > 0L) {
                        (1_000_000_000.0 / minFrameDurationNs).roundToInt()
                    } else 30

                    val candidateFps = listOf(24, 30, 60).filter { targetFps ->
                        val rangeSupports = fpsRanges.any { it.upper >= targetFps && it.lower <= targetFps }
                        rangeSupports && targetFps <= maxFpsByDuration
                    }.ifEmpty {
                        listOf(30).filter { it <= maxFpsByDuration }.ifEmpty { listOf(24) }
                    }
                    ResolutionFpsSupport(
                        resolution = res,
                        supportedFps = candidateFps,
                        maxSupportedFps = candidateFps.maxOrNull() ?: 30
                    )
                }
            }

            val hevcCaps = findBestVideoEncoderCaps("video/hevc")
            val avcCaps = findBestVideoEncoderCaps("video/avc")
            val maxBitrate = ((hevcCaps?.bitrateRange?.upper ?: avcCaps?.bitrateRange?.upper ?: 60_000_000) / 1_000_000)
                .coerceIn(20, 150)

            CameraCapabilities(
                cameraId = cameraId,
                isFrontFacing = isFront,
                hardwareLevelLabel = hwLabel,
                hasManualSensor = hasManualSensor && isoRange != null && expRange != null,
                hasManualPostProcessing = hasManualPost,
                isoRange = isoRange,
                exposureTimeRangeNs = expRange,
                minFocusDistanceDiopters = minFocusDist,
                supportsManualFocus = supportsManualFocus,
                exposureCompRange = aeCompRange,
                exposureCompStep = aeStep,
                supportsManualWhiteBalance = hasManualPost,
                supportedAwbModes = awbModes,
                minZoom = minZoom,
                maxZoom = maxZoom.coerceAtLeast(1f),
                supportsOis = supportsOis,
                supportsEis = supportsEis,
                supports10BitHlg = supports10BitHlg,
                supportsRaw = supportsRaw,
                supportsHardwareDepth = supportsDepth,
                supportsTonemapCurve = supportsTonemapCurve,
                resolutionSupport = resSupport,
                supportsHevcEncoder = hevcCaps != null,
                maxEncoderBitrateMbps = maxBitrate,
                bitDepthLabel = if (supports10BitHlg) "8-bit SDR / 10-bit HLG" else "8-bit SDR",
                colorFormatLabel = if (supports10BitHlg) "YUV_420_888 / P010" else "YUV_420_888 (Rec.709)"
            )
        }.getOrElse {
            CameraCapabilities(cameraId = cameraId)
        }
    }

    fun selectBestPreviewSize(cameraId: String, targetWidth: Int, targetHeight: Int): Size {
        return runCatching {
            val chars = cameraManager.getCameraCharacteristics(cameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
            sizes.firstOrNull { it.width == targetWidth && it.height == targetHeight }
                ?: sizes.filter { it.width <= targetWidth && it.height <= targetHeight }
                    .maxByOrNull { it.width * it.height }
                ?: sizes.minByOrNull { kotlin.math.abs(it.width * it.height - targetWidth * targetHeight) }
                ?: Size(1920, 1080)
        }.getOrDefault(Size(1920, 1080))
    }

    fun selectBestPhotoSize(cameraId: String): Size {
        return runCatching {
            val chars = cameraManager.getCameraCharacteristics(cameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(android.graphics.ImageFormat.JPEG)?.toList().orEmpty()
            sizes.maxByOrNull { it.width * it.height } ?: Size(1920, 1080)
        }.getOrDefault(Size(1920, 1080))
    }

    private fun findBestVideoEncoderCaps(mime: String): MediaCodecInfo.VideoCapabilities? {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        for (info in list.codecInfos) {
            if (!info.isEncoder) continue
            if (info.supportedTypes.any { it.equals(mime, ignoreCase = true) }) {
                val caps = runCatching { info.getCapabilitiesForType(mime).videoCapabilities }.getOrNull()
                if (caps != null) return caps
            }
        }
        return null
    }
}
