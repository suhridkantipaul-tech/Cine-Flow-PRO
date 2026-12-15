package com.example.ui.viewmodel

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.provider.MediaStore
import android.util.Size
import android.view.Surface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioCaptureEngine
import com.example.camera.Camera2Engine
import com.example.camera.CameraCapabilityInspector
import com.example.core.model.AudioInputDevice
import com.example.core.model.AudioMeterState
import com.example.core.model.BokehStyle
import com.example.core.model.CameraCapabilities
import com.example.core.model.CaptureMode
import com.example.core.model.ColorGradeParams
import com.example.core.model.ColorProfileMode
import com.example.core.model.LensEffectsParams
import com.example.core.model.LutCategory
import com.example.core.model.LutInfo
import com.example.core.model.ManualCameraSettings
import com.example.core.model.PortraitConfig
import com.example.core.model.RecordingConfig
import com.example.core.model.StabilizationMode
import com.example.core.model.StudioSection
import com.example.core.model.SystemTelemetry
import com.example.core.model.TrackedSubject
import com.example.core.model.VideoClipItem
import com.example.core.model.VideoCodec
import com.example.core.model.VideoResolution
import com.example.data.preferences.CinePreferences
import com.example.data.repository.CineRepository
import com.example.data.repository.GradePresetItem
import com.example.gl.CineGlPipeline
import com.example.gl.GlPipelineParams
import com.example.lut.CubeLutEngine
import com.example.portrait.MaskSidecarRecorder
import com.example.portrait.PortraitSegmentationEngine
import com.example.recording.VideoRecordingEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

data class CineFlowUiState(
    val permissionsGranted: Boolean = false,
    val activeSection: StudioSection = StudioSection.CAMERA,
    val captureMode: CaptureMode = CaptureMode.VIDEO,
    val isFrontCamera: Boolean = false,
    val capabilities: CameraCapabilities = CameraCapabilities(),
    val manualSettings: ManualCameraSettings = ManualCameraSettings(),
    val recordingConfig: RecordingConfig = RecordingConfig(),
    val portraitConfig: PortraitConfig = PortraitConfig(),
    val trackedSubjects: List<TrackedSubject> = emptyList(),
    val availableLuts: List<LutInfo> = CubeLutEngine.getBuiltInLuts(),
    val activeLut: LutInfo? = null,
    val lutIntensity: Float = 0.85f,
    val colorGrade: ColorGradeParams = ColorGradeParams(),
    val lensEffects: LensEffectsParams = LensEffectsParams(),
    val savedPresets: List<GradePresetItem> = emptyList(),
    val clips: List<VideoClipItem> = emptyList(),
    val compareSplitX: Float = 1.0f,
    val isRecording: Boolean = false,
    val recordingElapsedMs: Long = 0L,
    val audioMeter: AudioMeterState = AudioMeterState(),
    val audioDevices: List<AudioInputDevice> = emptyList(),
    val selectedAudioDeviceId: Int? = null,
    val telemetry: SystemTelemetry = SystemTelemetry(),
    val histogramBins: FloatArray = FloatArray(24),
    val showGridOverlay: Boolean = true,
    val showHistogramOverlay: Boolean = true,
    val previewAspectRatio: Float = 16f / 9f,
    val statusMessage: String? = null
)

class CineFlowViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val repository = CineRepository(context)
    private val preferences = CinePreferences(context)
    private val capabilityInspector = CameraCapabilityInspector(context)
    private val audioEngine = AudioCaptureEngine(context)
    private val recordingEngine = VideoRecordingEngine(context)

    private val _uiState = MutableStateFlow(CineFlowUiState())
    val uiState: StateFlow<CineFlowUiState> = _uiState.asStateFlow()

    private var maskSidecarRecorder: MaskSidecarRecorder? = null
    private var activeMaskSidecarFile: File? = null
    private var recordingTimerJob: Job? = null
    private var recordingStartMs = 0L
    private var lastSurfaceTexture: SurfaceTexture? = null
    private var isCameraOpened = false

    private val portraitEngine = PortraitSegmentationEngine(
        onMaskReady = { maskUpdate ->
            glPipeline.pushMaskFrame(maskUpdate)
            val rec = maskSidecarRecorder
            if (_uiState.value.isRecording && rec != null) {
                val tsMs = (System.currentTimeMillis() - recordingStartMs).coerceAtLeast(0L)
                rec.writeFrame(tsMs, maskUpdate.rawBytes)
            }
        },
        onSubjectsUpdated = { subjects ->
            _uiState.update { it.copy(trackedSubjects = subjects) }
        }
    )

    private val glPipeline = CineGlPipeline(
        onCameraTextureReady = { st ->
            lastSurfaceTexture = st
            if (_uiState.value.permissionsGranted && !isCameraOpened) {
                viewModelScope.launch(Dispatchers.Main) {
                    openCurrentCamera()
                }
            }
        },
        onHistogramUpdated = { bins ->
            _uiState.update { it.copy(histogramBins = bins) }
        }
    )

    private val cameraEngine = Camera2Engine(
        context = context,
        onAnalysisImage = { image, orientation, isFront ->
            portraitEngine.processCamera2Image(image, orientation, isFront)
        },
        onPhotoCaptured = { jpegBytes ->
            savePhotoToMediaStore(jpegBytes)
        },
        onCameraError = { msg ->
            postStatus(msg)
        }
    )

    init {
        glPipeline.start()
        observeDataFlows()
        startTelemetryPolling()
    }

    private fun observeDataFlows() {
        viewModelScope.launch {
            preferences.settingsFlow.collect { saved ->
                _uiState.update { state ->
                    state.copy(
                        recordingConfig = saved.recordingConfig,
                        showGridOverlay = saved.showRuleOfThirdsGrid,
                        showHistogramOverlay = saved.showHistogramOverlay,
                        selectedAudioDeviceId = saved.preferredAudioDeviceId
                    )
                }
                audioEngine.selectInputDevice(saved.preferredAudioDeviceId)
                pushGlParams()
            }
        }
        viewModelScope.launch {
            repository.allLuts.collect { luts ->
                _uiState.update { it.copy(availableLuts = luts) }
            }
        }
        viewModelScope.launch {
            repository.allPresets.collect { presets ->
                _uiState.update { it.copy(savedPresets = presets) }
            }
        }
        viewModelScope.launch {
            repository.allClips.collect { clips ->
                _uiState.update { it.copy(clips = clips) }
            }
        }
        viewModelScope.launch {
            audioEngine.meterState.collect { meter ->
                _uiState.update { it.copy(audioMeter = meter) }
            }
        }
        viewModelScope.launch {
            audioEngine.availableDevices.collect { devices ->
                _uiState.update { it.copy(audioDevices = devices) }
            }
        }
    }

    private fun startTelemetryPolling() {
        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: 100
                val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val pct = ((level / scale.toFloat()) * 100).toInt().coerceIn(0, 100)
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

                val stat = StatFs(Environment.getDataDirectory().path)
                val availGb = (stat.availableBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)).toFloat()

                val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                val (thermalLabel, throttling) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    when (pm.currentThermalStatus) {
                        PowerManager.THERMAL_STATUS_NONE, PowerManager.THERMAL_STATUS_LIGHT -> "NOMINAL" to false
                        PowerManager.THERMAL_STATUS_MODERATE -> "WARM" to false
                        PowerManager.THERMAL_STATUS_SEVERE -> "HIGH TEMP" to true
                        else -> "CRITICAL" to true
                    }
                } else {
                    "NOMINAL" to false
                }

                _uiState.update {
                    it.copy(
                        telemetry = SystemTelemetry(
                            batteryPercent = pct,
                            isCharging = charging,
                            availableStorageGb = availGb,
                            thermalStatusLabel = thermalLabel,
                            isThermalThrottling = throttling
                        )
                    )
                }
                delay(4_000)
            }
        }
    }

    fun onPermissionsResult(granted: Boolean) {
        _uiState.update { it.copy(permissionsGranted = granted) }
        if (granted) {
            audioEngine.startMonitoring()
            if (lastSurfaceTexture != null && !isCameraOpened) {
                openCurrentCamera()
            }
        }
    }

    fun onPreviewSurfaceReady(surface: Surface, width: Int, height: Int) {
        glPipeline.attachPreviewSurface(surface, width, height)
    }

    fun onPreviewSurfaceDestroyed() {
        glPipeline.detachPreviewSurface()
    }

    fun openCurrentCamera() {
        val st = lastSurfaceTexture ?: glPipeline.getCameraSurfaceTexture() ?: return
        if (!_uiState.value.permissionsGranted) return

        val state = _uiState.value
        val cameraId = capabilityInspector.findCameraId(state.isFrontCamera) ?: return
        val caps = capabilityInspector.inspect(cameraId)

        // Ensure current recording config stays strictly within real hardware support
        val validatedConfig = validateRecordingConfig(state.recordingConfig, caps)
        val previewSize = capabilityInspector.selectBestPreviewSize(
            cameraId,
            validatedConfig.resolution.width,
            validatedConfig.resolution.height
        )
        val photoSize = capabilityInspector.selectBestPhotoSize(cameraId)

        val defaultManual = ManualCameraSettings(
            iso = caps.isoRange?.let { 200.coerceIn(it.first, it.last) } ?: 200,
            shutterSpeedNs = caps.exposureTimeRangeNs?.let { (1_000_000_000L / 48L).coerceIn(it.first, it.last) } ?: (1_000_000_000L / 48L),
            zoomRatio = 1.0f.coerceIn(caps.minZoom, caps.maxZoom),
            exposureCompensationIndex = 0.coerceIn(caps.exposureCompRange.first, caps.exposureCompRange.last)
        )

        isCameraOpened = true
        _uiState.update {
            it.copy(
                capabilities = caps,
                recordingConfig = validatedConfig,
                manualSettings = defaultManual,
                previewAspectRatio = previewSize.width.toFloat() / previewSize.height.coerceAtLeast(1)
            )
        }

        cameraEngine.openCamera(
            cameraId = cameraId,
            capabilities = caps,
            surfaceTexture = st,
            previewSize = previewSize,
            photoSize = photoSize,
            enablePortraitAnalysis = state.portraitConfig.enabled,
            initialManualSettings = defaultManual,
            initialRecordingConfig = validatedConfig
        )
        pushGlParams()
    }

    private fun validateRecordingConfig(config: RecordingConfig, caps: CameraCapabilities): RecordingConfig {
        val resSupport = caps.resolutionSupport.firstOrNull { it.resolution == config.resolution }
            ?: caps.resolutionSupport.firstOrNull()
        val res = resSupport?.resolution ?: VideoResolution.FHD_1080P
        val fps = if (resSupport != null && resSupport.supportedFps.contains(config.fps)) {
            config.fps
        } else {
            resSupport?.supportedFps?.firstOrNull() ?: 30
        }
        val codec = if (config.codec == VideoCodec.H265 && !caps.supportsHevcEncoder) VideoCodec.H264 else config.codec
        val stab = when (config.stabilization) {
            StabilizationMode.OIS -> if (caps.supportsOis) StabilizationMode.OIS else if (caps.supportsEis) StabilizationMode.EIS else StabilizationMode.OFF
            StabilizationMode.EIS -> if (caps.supportsEis) StabilizationMode.EIS else StabilizationMode.OFF
            StabilizationMode.HYBRID -> if (caps.supportsOis && caps.supportsEis) StabilizationMode.HYBRID else if (caps.supportsEis) StabilizationMode.EIS else StabilizationMode.OFF
            StabilizationMode.OFF -> StabilizationMode.OFF
        }
        val profile = if (config.colorProfile == ColorProfileMode.HLG_10BIT && !caps.supports10BitHlg) {
            ColorProfileMode.FLAT_LOG
        } else config.colorProfile
        val bitrate = config.bitrateMbps.coerceIn(10, caps.maxEncoderBitrateMbps)
        return config.copy(
            resolution = res,
            fps = fps,
            codec = codec,
            stabilization = stab,
            colorProfile = profile,
            bitrateMbps = bitrate
        )
    }

    fun switchSection(section: StudioSection) {
        _uiState.update { it.copy(activeSection = section) }
    }

    fun setCaptureMode(mode: CaptureMode) {
        if (_uiState.value.isRecording) return
        _uiState.update { it.copy(captureMode = mode) }
    }

    fun toggleFrontBackCamera() {
        if (_uiState.value.isRecording) return
        _uiState.update { it.copy(isFrontCamera = !it.isFrontCamera) }
        portraitEngine.resetTemporalHistory()
        openCurrentCamera()
    }

    fun updateManualSettings(transform: (ManualCameraSettings) -> ManualCameraSettings) {
        val updated = transform(_uiState.value.manualSettings)
        _uiState.update { it.copy(manualSettings = updated) }
        cameraEngine.updateSettings(updated, _uiState.value.recordingConfig)
    }

    fun onTapPreview(normalizedX: Float, normalizedY: Float) {
        val state = _uiState.value
        // Check if tap selects a tracked face/subject when portrait tracking is active
        if (state.portraitConfig.enabled && state.portraitConfig.subjectTrackingEnabled) {
            val hit = state.trackedSubjects.firstOrNull { sub ->
                normalizedX in sub.normalizedBounds.left..sub.normalizedBounds.right &&
                    normalizedY in sub.normalizedBounds.top..sub.normalizedBounds.bottom
            }
            if (hit != null) {
                updatePortraitConfig { it.copy(lockedTrackingId = hit.trackingId) }
                postStatus("Locked tracking on subject #${hit.trackingId}")
            }
        }
        updateManualSettings { it.copy(tapFocusPoint = normalizedX to normalizedY) }
        cameraEngine.triggerTapToFocus(normalizedX, normalizedY)
    }

    fun updateRecordingConfig(transform: (RecordingConfig) -> RecordingConfig) {
        if (_uiState.value.isRecording) {
            postStatus("Stop recording before changing format")
            return
        }
        val caps = _uiState.value.capabilities
        val old = _uiState.value.recordingConfig
        val updated = validateRecordingConfig(transform(old), caps)
        _uiState.update { it.copy(recordingConfig = updated) }
        viewModelScope.launch { preferences.updateRecordingConfig(updated) }
        if (updated.resolution != old.resolution || updated.fps != old.fps) {
            openCurrentCamera()
        } else {
            cameraEngine.updateSettings(_uiState.value.manualSettings, updated)
            pushGlParams()
        }
    }

    fun updatePortraitConfig(transform: (PortraitConfig) -> PortraitConfig) {
        val old = _uiState.value.portraitConfig
        val updated = transform(old)
        _uiState.update { it.copy(portraitConfig = updated) }
        portraitEngine.updateConfig(updated)
        if (updated.enabled != old.enabled) {
            if (!updated.enabled) portraitEngine.resetTemporalHistory()
            if (!_uiState.value.isRecording) {
                openCurrentCamera()
            }
        }
        pushGlParams()
    }

    fun selectLut(lut: LutInfo?) {
        _uiState.update { it.copy(activeLut = lut) }
        if (lut == null) {
            glPipeline.setLut(null)
        } else {
            viewModelScope.launch(Dispatchers.IO) {
                val parsed = CubeLutEngine.loadLut(lut)
                glPipeline.setLut(parsed)
            }
        }
        pushGlParams()
    }

    fun updateLutIntensity(intensity: Float) {
        _uiState.update { it.copy(lutIntensity = intensity.coerceIn(0f, 1f)) }
        pushGlParams()
    }

    fun importCubeLut(uri: Uri, category: LutCategory) {
        viewModelScope.launch {
            val result = repository.importCubeLut(uri, category)
            result.onSuccess { imported ->
                selectLut(imported)
                postStatus("Imported LUT: ${imported.name}")
            }.onFailure { err ->
                postStatus("LUT import failed: ${err.message}")
            }
        }
    }

    fun updateColorGrade(transform: (ColorGradeParams) -> ColorGradeParams) {
        _uiState.update { it.copy(colorGrade = transform(it.colorGrade)) }
        pushGlParams()
    }

    fun resetColorGrade() {
        _uiState.update { it.copy(colorGrade = ColorGradeParams(), compareSplitX = 1.0f) }
        pushGlParams()
    }

    fun updateLensEffects(transform: (LensEffectsParams) -> LensEffectsParams) {
        _uiState.update { it.copy(lensEffects = transform(it.lensEffects)) }
        pushGlParams()
    }

    fun setCompareSplit(splitX: Float) {
        _uiState.update { it.copy(compareSplitX = splitX.coerceIn(0.05f, 1.0f)) }
        pushGlParams()
    }

    fun saveGradePreset(name: String) {
        val state = _uiState.value
        viewModelScope.launch {
            repository.saveGradePreset(
                name = name,
                grade = state.colorGrade,
                lens = state.lensEffects,
                lutId = state.activeLut?.id,
                lutIntensity = state.lutIntensity
            )
            postStatus("Saved preset \"$name\"")
        }
    }

    fun applyGradePreset(preset: GradePresetItem) {
        val lut = _uiState.value.availableLuts.firstOrNull { it.id == preset.lutId }
        _uiState.update {
            it.copy(
                colorGrade = preset.colorGrade,
                lensEffects = preset.lensEffects,
                lutIntensity = preset.lutIntensity
            )
        }
        selectLut(lut)
        pushGlParams()
        postStatus("Applied preset \"${preset.name}\"")
    }

    fun deletePreset(id: Long) {
        viewModelScope.launch { repository.deletePreset(id) }
    }

    fun selectAudioDevice(deviceId: Int?) {
        _uiState.update { it.copy(selectedAudioDeviceId = deviceId) }
        audioEngine.selectInputDevice(deviceId)
        viewModelScope.launch { preferences.updatePreferredAudioDevice(deviceId) }
    }

    fun refreshAudioDevices() {
        audioEngine.refreshInputDevices()
    }

    fun toggleGridOverlay(enabled: Boolean) {
        _uiState.update { it.copy(showGridOverlay = enabled) }
        viewModelScope.launch { preferences.updateGridOverlay(enabled) }
    }

    fun toggleHistogramOverlay(enabled: Boolean) {
        _uiState.update { it.copy(showHistogramOverlay = enabled) }
        viewModelScope.launch { preferences.updateHistogramOverlay(enabled) }
    }

    fun onShutterAction() {
        val state = _uiState.value
        if (!state.permissionsGranted) return
        if (state.captureMode == CaptureMode.PHOTO) {
            cameraEngine.captureStillPhoto()
        } else {
            if (state.isRecording) stopVideoRecording() else startVideoRecording()
        }
    }

    private fun startVideoRecording() {
        val state = _uiState.value
        val encoderSurface = recordingEngine.startRecording(
            config = state.recordingConfig,
            audioEngine = audioEngine,
            onError = { err ->
                postStatus(err)
                _uiState.update { it.copy(isRecording = false, recordingElapsedMs = 0L) }
            }
        ) ?: return

        recordingStartMs = System.currentTimeMillis()
        if (state.portraitConfig.enabled && state.recordingConfig.recordPortraitMaskSidecar) {
            val maskDir = File(context.filesDir, "masks").apply { mkdirs() }
            val maskFile = File(maskDir, "mask_${recordingStartMs}.cflowmask")
            activeMaskSidecarFile = maskFile
            maskSidecarRecorder = MaskSidecarRecorder(maskFile).apply { start(160, 120) }
        } else {
            activeMaskSidecarFile = null
            maskSidecarRecorder = null
        }

        glPipeline.attachEncoderSurface(
            surface = encoderSurface,
            width = state.recordingConfig.resolution.width,
            height = state.recordingConfig.resolution.height
        )

        _uiState.update { it.copy(isRecording = true, recordingElapsedMs = 0L) }
        recordingTimerJob?.cancel()
        recordingTimerJob = viewModelScope.launch {
            while (isActive && _uiState.value.isRecording) {
                _uiState.update { it.copy(recordingElapsedMs = System.currentTimeMillis() - recordingStartMs) }
                delay(100)
            }
        }
    }

    private fun stopVideoRecording() {
        recordingTimerJob?.cancel()
        recordingTimerJob = null
        glPipeline.detachEncoderSurface()

        val state = _uiState.value
        val hasMask = maskSidecarRecorder?.stop() == true
        val maskPath = if (hasMask) activeMaskSidecarFile?.absolutePath else null
        maskSidecarRecorder = null
        activeMaskSidecarFile = null

        val result = recordingEngine.stopRecording(audioEngine)
        _uiState.update { it.copy(isRecording = false, recordingElapsedMs = 0L) }

        if (result != null) {
            val savedLutId = if (state.recordingConfig.colorProfile == ColorProfileMode.FLAT_LOG && !state.recordingConfig.applyLutToRecording) {
                // Save LUT choice non-destructively so Editor opens with the previewed LUT
                state.activeLut?.id
            } else if (!state.recordingConfig.applyLutToRecording) {
                state.activeLut?.id
            } else null

            viewModelScope.launch {
                repository.saveRecordedClip(
                    uri = result.uri,
                    title = result.title,
                    durationMs = result.durationMs,
                    width = result.width,
                    height = result.height,
                    fps = result.fps,
                    codec = result.codec,
                    bitrateMbps = result.bitrateMbps,
                    colorProfile = state.recordingConfig.colorProfile.label,
                    bitDepth = state.capabilities.bitDepthLabel,
                    colorFormat = state.capabilities.colorFormatLabel,
                    hasPortraitMaskData = hasMask,
                    maskSidecarPath = maskPath,
                    activeLutId = savedLutId,
                    lutIntensity = state.lutIntensity,
                    colorGrade = state.colorGrade,
                    lensEffects = state.lensEffects,
                    portraitBlurIntensity = if (state.portraitConfig.enabled) state.portraitConfig.blurIntensity else 0f,
                    fileSizeBytes = result.fileSizeBytes
                )
                postStatus("Saved ${result.title} (${state.recordingConfig.resolution.label} ${result.fps}fps)")
            }
        }
    }

    private fun savePhotoToMediaStore(jpegBytes: ByteArray) {
        viewModelScope.launch(Dispatchers.IO) {
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "CINEFLOW_STILL_$timestamp.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CINE_FLOW")
                }
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(jpegBytes) }
                    postStatus("Still saved to Pictures/CINE_FLOW")
                }.onFailure {
                    postStatus("Failed saving photo: ${it.message}")
                }
            }
        }
    }

    fun registerExternalVideo(uri: Uri, onLoaded: (Long) -> Unit) {
        viewModelScope.launch {
            val id = repository.registerExternalVideo(uri)
            onLoaded(id)
        }
    }

    fun deleteClip(clipId: Long) {
        viewModelScope.launch { repository.deleteClip(clipId) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun postStatus(msg: String) {
        _uiState.update { it.copy(statusMessage = msg) }
    }

    private fun pushGlParams() {
        val s = _uiState.value
        glPipeline.updateParams(
            GlPipelineParams(
                portrait = s.portraitConfig,
                grade = s.colorGrade,
                lens = s.lensEffects,
                lutIntensity = s.lutIntensity,
                lutEnabled = s.activeLut != null,
                colorProfile = s.recordingConfig.colorProfile,
                supportsHardwareTonemap = s.capabilities.supportsTonemapCurve,
                applyLutToRecording = s.recordingConfig.applyLutToRecording,
                compareSplitX = s.compareSplitX
            )
        )
    }

    fun onPauseLifecycle() {
        if (_uiState.value.isRecording) {
            stopVideoRecording()
        }
        cameraEngine.closeCamera()
        isCameraOpened = false
        audioEngine.stopMonitoring()
    }

    fun onResumeLifecycle() {
        if (_uiState.value.permissionsGranted) {
            audioEngine.startMonitoring()
            if (lastSurfaceTexture != null && !isCameraOpened) {
                openCurrentCamera()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        recordingTimerJob?.cancel()
        cameraEngine.closeCamera()
        audioEngine.stopMonitoring()
        portraitEngine.release()
        glPipeline.release()
    }
}
