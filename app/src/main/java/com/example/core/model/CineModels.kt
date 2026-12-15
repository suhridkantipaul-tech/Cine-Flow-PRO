package com.example.core.model

import com.squareup.moshi.JsonClass

enum class CaptureMode {
    VIDEO,
    PHOTO
}

enum class StudioSection {
    CAMERA,
    PORTRAIT,
    LUT_STUDIO,
    COLOR_GRADING,
    GALLERY,
    SETTINGS
}

enum class VideoResolution(val label: String, val width: Int, val height: Int) {
    FHD_1080P("1080p", 1920, 1080),
    UHD_4K("4K UHD", 3840, 2160)
}

enum class VideoCodec(val label: String, val mimeType: String) {
    H264("H.264", "video/avc"),
    H265("H.265 / HEVC", "video/hevc")
}

enum class StabilizationMode(val label: String) {
    OFF("Off"),
    EIS("Electronic (EIS)"),
    OIS("Optical (OIS)"),
    HYBRID("OIS + EIS")
}

enum class ColorProfileMode(val label: String, val shortLabel: String) {
    STANDARD("Rec.709 Standard", "STD"),
    FLAT_LOG("Flat / Log Curve", "FLAT"),
    HLG_10BIT("10-bit HLG HDR", "HLG10")
}

enum class BokehStyle(val label: String) {
    NATURAL("Natural"),
    SOFT("Soft"),
    STRONG("Strong"),
    ANAMORPHIC("Anamorphic Oval")
}

enum class LutCategory(val displayName: String) {
    CINEMATIC("Cinematic"),
    TEAL_ORANGE("Teal & Orange"),
    FILM_LOOK("Film Look"),
    KODAK_INSPIRED("Kodak Inspired"),
    VINTAGE("Vintage"),
    NATURAL("Natural"),
    MOODY("Moody"),
    BLACK_WHITE("Black & White")
}

data class ResolutionFpsSupport(
    val resolution: VideoResolution,
    val supportedFps: List<Int>,
    val maxSupportedFps: Int
)

data class CameraCapabilities(
    val cameraId: String = "0",
    val isFrontFacing: Boolean = false,
    val hardwareLevelLabel: String = "LIMITED",
    val hasManualSensor: Boolean = false,
    val hasManualPostProcessing: Boolean = false,
    val isoRange: IntRange? = null,
    val exposureTimeRangeNs: LongRange? = null,
    val minFocusDistanceDiopters: Float = 0f,
    val supportsManualFocus: Boolean = false,
    val exposureCompRange: IntRange = 0..0,
    val exposureCompStep: Float = 0.33f,
    val supportsManualWhiteBalance: Boolean = false,
    val supportedAwbModes: List<Int> = emptyList(),
    val minZoom: Float = 1f,
    val maxZoom: Float = 1f,
    val supportsOis: Boolean = false,
    val supportsEis: Boolean = false,
    val supports10BitHlg: Boolean = false,
    val supportsRaw: Boolean = false,
    val supportsHardwareDepth: Boolean = false,
    val supportsTonemapCurve: Boolean = false,
    val resolutionSupport: List<ResolutionFpsSupport> = emptyList(),
    val supportsHevcEncoder: Boolean = false,
    val maxEncoderBitrateMbps: Int = 100,
    val bitDepthLabel: String = "8-bit",
    val colorFormatLabel: String = "YUV_420_888 (Rec.709)"
)

data class ManualCameraSettings(
    val isManualIso: Boolean = false,
    val iso: Int = 200,
    val isManualShutter: Boolean = false,
    val shutterSpeedNs: Long = 1_000_000_000L / 48L,
    val isManualFocus: Boolean = false,
    val focusDistanceNormalized: Float = 0.5f, // 0 = infinity, 1 = macro
    val isManualWhiteBalance: Boolean = false,
    val whiteBalanceKelvin: Int = 5600,
    val exposureCompensationIndex: Int = 0,
    val zoomRatio: Float = 1.0f,
    val tapFocusPoint: Pair<Float, Float>? = null
)

data class RecordingConfig(
    val resolution: VideoResolution = VideoResolution.FHD_1080P,
    val fps: Int = 30,
    val codec: VideoCodec = VideoCodec.H264,
    val bitrateMbps: Int = 35,
    val stabilization: StabilizationMode = StabilizationMode.EIS,
    val colorProfile: ColorProfileMode = ColorProfileMode.STANDARD,
    val applyLutToRecording: Boolean = false, // false = preserve flat/original & preview LUT
    val recordPortraitMaskSidecar: Boolean = true
)

data class PortraitConfig(
    val enabled: Boolean = false,
    val bokehStyle: BokehStyle = BokehStyle.NATURAL,
    val blurIntensity: Float = 0.55f,
    val apertureFStop: Float = 2.0f, // f/1.4 .. f/11
    val focusTransitionSpeed: Float = 0.45f,
    val edgeRefinement: Float = 0.7f,
    val temporalSmoothing: Float = 0.75f,
    val subjectTrackingEnabled: Boolean = true,
    val lockedTrackingId: Int? = null
)

data class TrackedSubject(
    val trackingId: Int,
    val normalizedBounds: NormalizedRect,
    val isLocked: Boolean
)

data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class LutInfo(
    val id: String,
    val name: String,
    val category: LutCategory,
    val size: Int,
    val isBuiltIn: Boolean,
    val filePath: String? = null
)

@JsonClass(generateAdapter = true)
data class ColorGradeParams(
    val exposure: Float = 0f,        // -2.0 .. +2.0 EV
    val contrast: Float = 1.0f,      // 0.5 .. 1.6
    val saturation: Float = 1.0f,    // 0.0 .. 2.0
    val temperature: Float = 0f,     // -1.0 (cool) .. +1.0 (warm)
    val tint: Float = 0f,            // -1.0 (green) .. +1.0 (magenta)
    val highlights: Float = 0f,      // -1.0 .. +1.0
    val shadows: Float = 0f,         // -1.0 .. +1.0
    val whites: Float = 0f,          // -1.0 .. +1.0
    val blacks: Float = 0f,          // -1.0 .. +1.0
    val vibrance: Float = 0f,        // -1.0 .. +1.0
    val sharpness: Float = 0.1f,     // 0.0 .. 1.0
    val fade: Float = 0f,            // 0.0 .. 0.4
    val vignette: Float = 0f         // 0.0 .. 1.0
)

@JsonClass(generateAdapter = true)
data class LensEffectsParams(
    val anamorphicEnabled: Boolean = false,
    val anamorphicIntensity: Float = 0.5f,
    val distortionCorrection: Float = 0f, // -0.5 .. +0.5
    val filmGrain: Float = 0f,            // 0.0 .. 1.0
    val halation: Float = 0f,             // 0.0 .. 1.0
    val lensVignette: Float = 0f,         // 0.0 .. 1.0
    val chromaticAberration: Float = 0f   // 0.0 .. 1.0
)

data class AudioInputDevice(
    val id: Int,
    val name: String,
    val typeLabel: String,
    val isExternal: Boolean
)

data class AudioMeterState(
    val peakDb: Float = -60f,
    val rmsDb: Float = -60f,
    val isClipping: Boolean = false,
    val activeDeviceName: String = "Internal Mic"
)

data class SystemTelemetry(
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val availableStorageGb: Float = 0f,
    val thermalStatusLabel: String = "NOMINAL",
    val isThermalThrottling: Boolean = false
)

data class VideoClipItem(
    val id: Long,
    val mediaStoreUri: String,
    val title: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val fps: Int,
    val codec: String,
    val bitrateMbps: Int,
    val colorProfile: String,
    val bitDepth: String,
    val colorFormat: String,
    val hasPortraitMaskData: Boolean,
    val maskSidecarPath: String?,
    val activeLutId: String?,
    val lutIntensity: Float,
    val colorGrade: ColorGradeParams,
    val lensEffects: LensEffectsParams,
    val portraitBlurIntensity: Float,
    val createdAtMs: Long,
    val fileSizeBytes: Long
)
