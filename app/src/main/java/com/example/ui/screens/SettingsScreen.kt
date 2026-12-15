package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.model.ColorProfileMode
import com.example.core.model.StabilizationMode
import com.example.core.model.VideoCodec
import com.example.core.model.VideoResolution
import com.example.ui.components.CineChip
import com.example.ui.components.ProSliderRow
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineCyan
import com.example.ui.theme.CineEmerald
import com.example.ui.theme.CineObsidian
import com.example.ui.theme.CineSilver
import com.example.ui.theme.CineSlate
import com.example.ui.theme.CineSurface
import com.example.ui.theme.CineSurfaceElevated
import com.example.ui.theme.CineWarning
import com.example.ui.theme.CineWhite
import com.example.ui.viewmodel.CineFlowUiState
import com.example.ui.viewmodel.CineFlowViewModel
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    uiState: CineFlowUiState,
    viewModel: CineFlowViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val caps = uiState.capabilities
    val rec = uiState.recordingConfig

    Scaffold(
        containerColor = CineObsidian,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Camera", tint = CineWhite)
                }
                Spacer(Modifier.width(8.dp))
                Column {
                    Text("CINEMA RECORDING & HARDWARE", style = MaterialTheme.typography.titleMedium, color = CineWhite)
                    Text("Sensor ID ${caps.cameraId} • Camera2 ${caps.hardwareLevelLabel}", style = MaterialTheme.typography.labelSmall, color = CineAmber)
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Resolution & FPS (Hardware-Validated)
            SettingsSectionCard(title = "VIDEO FORMAT & FRAME RATE") {
                Text("Resolution (queried from StreamConfigurationMap)", style = MaterialTheme.typography.labelSmall, color = CineSlate)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoResolution.entries.forEach { res ->
                        val sup = caps.resolutionSupport.firstOrNull { it.resolution == res }
                        CineChip(
                            label = if (sup != null) res.label else "${res.label} (UNSUP)",
                            selected = rec.resolution == res,
                            enabled = sup != null && !uiState.isRecording,
                            testTag = "settings_res_${res.name.lowercase()}",
                            onClick = { viewModel.updateRecordingConfig { it.copy(resolution = res) } }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text("Frame Rate for ${rec.resolution.label}", style = MaterialTheme.typography.labelSmall, color = CineSlate)
                val activeResSup = caps.resolutionSupport.firstOrNull { it.resolution == rec.resolution }
                val supportedFps = activeResSup?.supportedFps ?: listOf(30)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(24, 30, 60).forEach { fps ->
                        val ok = supportedFps.contains(fps)
                        CineChip(
                            label = if (ok) "${fps} FPS" else "${fps} (UNSUP)",
                            selected = rec.fps == fps,
                            enabled = ok && !uiState.isRecording,
                            testTag = "settings_fps_$fps",
                            onClick = { viewModel.updateRecordingConfig { it.copy(fps = fps) } }
                        )
                    }
                }
            }

            // 2. Codec & Bitrate
            SettingsSectionCard(title = "ENCODER & BITRATE") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CineChip(
                        label = VideoCodec.H264.label,
                        selected = rec.codec == VideoCodec.H264,
                        enabled = !uiState.isRecording,
                        testTag = "settings_codec_h264",
                        onClick = { viewModel.updateRecordingConfig { it.copy(codec = VideoCodec.H264) } }
                    )
                    CineChip(
                        label = if (caps.supportsHevcEncoder) VideoCodec.H265.label else "HEVC (UNSUP)",
                        selected = rec.codec == VideoCodec.H265,
                        enabled = caps.supportsHevcEncoder && !uiState.isRecording,
                        testTag = "settings_codec_h265",
                        onClick = { viewModel.updateRecordingConfig { it.copy(codec = VideoCodec.H265) } }
                    )
                }

                ProSliderRow(
                    label = "Target Video Bitrate",
                    valueText = "${rec.bitrateMbps} Mbps",
                    value = rec.bitrateMbps.toFloat(),
                    valueRange = 10f..caps.maxEncoderBitrateMbps.toFloat().coerceAtLeast(20f),
                    enabled = !uiState.isRecording,
                    testTag = "settings_bitrate_slider",
                    onValueChange = { v -> viewModel.updateRecordingConfig { it.copy(bitrateMbps = v.roundToInt()) } }
                )
            }

            // 3. Log / Flat Profile & Stabilization
            SettingsSectionCard(title = "COLOR PIPELINE & STABILIZATION") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CineChip(
                        label = "Rec.709 STD",
                        selected = rec.colorProfile == ColorProfileMode.STANDARD,
                        enabled = !uiState.isRecording,
                        testTag = "settings_profile_std",
                        onClick = { viewModel.updateRecordingConfig { it.copy(colorProfile = ColorProfileMode.STANDARD) } }
                    )
                    CineChip(
                        label = "Flat / Log",
                        selected = rec.colorProfile == ColorProfileMode.FLAT_LOG,
                        enabled = !uiState.isRecording,
                        accentColor = CineCyan,
                        testTag = "settings_profile_flat",
                        onClick = { viewModel.updateRecordingConfig { it.copy(colorProfile = ColorProfileMode.FLAT_LOG) } }
                    )
                    CineChip(
                        label = if (caps.supports10BitHlg) "10-bit HLG" else "10-bit (UNSUP)",
                        selected = rec.colorProfile == ColorProfileMode.HLG_10BIT,
                        enabled = caps.supports10BitHlg && !uiState.isRecording,
                        accentColor = CineCyan,
                        testTag = "settings_profile_hlg",
                        onClick = { viewModel.updateRecordingConfig { it.copy(colorProfile = ColorProfileMode.HLG_10BIT) } }
                    )
                }

                Text(
                    text = if (rec.colorProfile == ColorProfileMode.FLAT_LOG) {
                        if (caps.supportsTonemapCurve) {
                            "Active: Hardware Camera2 TonemapCurve Log profile (NOT advertised as proprietary sensor Log). Bit Depth: ${caps.bitDepthLabel} • ${caps.colorFormatLabel}."
                        } else {
                            "Active: Software Flat Highlight Rolloff Pipeline (sensor lacks hardware TonemapCurve). Bit Depth: ${caps.bitDepthLabel}."
                        }
                    } else {
                        "Bit Depth: ${caps.bitDepthLabel} • Format: ${caps.colorFormatLabel}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (rec.colorProfile == ColorProfileMode.FLAT_LOG) CineCyan else CineSilver
                )

                Spacer(Modifier.height(6.dp))
                Text("Video Stabilization", style = MaterialTheme.typography.labelSmall, color = CineSlate)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CineChip("Off", rec.stabilization == StabilizationMode.OFF, !uiState.isRecording, testTag = "stab_off") {
                        viewModel.updateRecordingConfig { it.copy(stabilization = StabilizationMode.OFF) }
                    }
                    CineChip(
                        label = if (caps.supportsEis) "EIS" else "EIS (UNSUP)",
                        selected = rec.stabilization == StabilizationMode.EIS,
                        enabled = caps.supportsEis && !uiState.isRecording,
                        testTag = "stab_eis"
                    ) { viewModel.updateRecordingConfig { it.copy(stabilization = StabilizationMode.EIS) } }
                    CineChip(
                        label = if (caps.supportsOis) "OIS" else "OIS (UNSUP)",
                        selected = rec.stabilization == StabilizationMode.OIS,
                        enabled = caps.supportsOis && !uiState.isRecording,
                        testTag = "stab_ois"
                    ) { viewModel.updateRecordingConfig { it.copy(stabilization = StabilizationMode.OIS) } }
                }
            }

            // 4. Audio Input Routing
            SettingsSectionCard(title = "AUDIO INPUT SOURCE (48kHz AAC-LC)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Active: ${uiState.audioMeter.activeDeviceName}", style = MaterialTheme.typography.bodyMedium, color = CineEmerald)
                    IconButton(onClick = { viewModel.refreshAudioDevices() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh Microphones", tint = CineSilver)
                    }
                }
                if (uiState.audioDevices.isEmpty()) {
                    Text("Using default internal microphone.", style = MaterialTheme.typography.bodyMedium, color = CineSlate)
                } else {
                    uiState.audioDevices.forEach { dev ->
                        val selected = uiState.selectedAudioDeviceId == dev.id ||
                            (uiState.selectedAudioDeviceId == null && !dev.isExternal)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) CineAmber.copy(alpha = 0.16f) else CineSurfaceElevated)
                                .border(1.dp, if (selected) CineAmber else CineBorder, RoundedCornerShape(10.dp))
                                .clickable { viewModel.selectAudioDevice(dev.id) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Mic, contentDescription = null, tint = if (selected) CineAmber else CineSilver)
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(dev.name, style = MaterialTheme.typography.bodyMedium, color = CineWhite)
                                    Text(dev.typeLabel, style = MaterialTheme.typography.labelSmall, color = CineSlate)
                                }
                            }
                            if (dev.isExternal) {
                                Text("EXT", style = MaterialTheme.typography.labelSmall, color = CineCyan)
                            }
                        }
                    }
                }
            }

            // 5. Viewfinder & Telemetry Overlays
            SettingsSectionCard(title = "VIEWFINDER OVERLAYS & THERMAL") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Rule of Thirds Grid", style = MaterialTheme.typography.bodyMedium, color = CineWhite)
                    Switch(checked = uiState.showGridOverlay, onCheckedChange = { viewModel.toggleGridOverlay(it) })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Live GPU Luminance Histogram", style = MaterialTheme.typography.bodyMedium, color = CineWhite)
                    Switch(checked = uiState.showHistogramOverlay, onCheckedChange = { viewModel.toggleHistogramOverlay(it) })
                }
                Text(
                    text = "Thermal Status: ${uiState.telemetry.thermalStatusLabel} • Free Storage: ${String.format("%.2f", uiState.telemetry.availableStorageGb)} GB",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (uiState.telemetry.isThermalThrottling) CineWarning else CineSilver
                )
            }

            // 6. Hardware Capability Matrix
            SettingsSectionCard(title = "SENSOR HARDWARE DIAGNOSTICS") {
                CapabilityRow("Camera2 Hardware Level", caps.hardwareLevelLabel)
                CapabilityRow("Manual Sensor (ISO / Shutter)", if (caps.hasManualSensor) "Supported (${caps.isoRange})" else "Unsupported")
                CapabilityRow("Manual Focus Distance", if (caps.supportsManualFocus) "Supported (${caps.minFocusDistanceDiopters} diopters)" else "Unsupported")
                CapabilityRow("Manual Kelvin White Balance", if (caps.supportsManualWhiteBalance) "Supported" else "Unsupported")
                CapabilityRow("Hardware Tonemap Log Curve", if (caps.supportsTonemapCurve) "Supported" else "Software Flat Fallback")
                CapabilityRow("10-bit HLG Dynamic Range", if (caps.supports10BitHlg) "Supported" else "Unsupported (8-bit SDR)")
                CapabilityRow("Hardware Depth Output", if (caps.supportsHardwareDepth) "Supported" else "ML Segmentation Fallback")
                CapabilityRow("Optical Stabilization (OIS)", if (caps.supportsOis) "Supported" else "Unsupported")
                CapabilityRow("Electronic Stabilization (EIS)", if (caps.supportsEis) "Supported" else "Unsupported")
                CapabilityRow("RAW Capture Capability", if (caps.supportsRaw) "Supported" else "Unsupported")
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CineSurface)
            .border(1.dp, CineBorder, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = CineAmber)
        content()
    }
}

@Composable
private fun CapabilityRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = CineSilver, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.labelMedium, color = CineWhite)
    }
}
