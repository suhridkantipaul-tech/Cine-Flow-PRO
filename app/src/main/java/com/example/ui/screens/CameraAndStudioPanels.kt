package com.example.ui.screens

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FaceRetouchingNatural
import androidx.compose.material.icons.filled.Filter
import androidx.compose.material.icons.filled.LensBlur
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.model.BokehStyle
import com.example.core.model.CaptureMode
import com.example.core.model.ColorProfileMode
import com.example.core.model.LutCategory
import com.example.core.model.StudioSection
import com.example.ui.components.AudioLevelMeterBar
import com.example.ui.components.CineChip
import com.example.ui.components.CinemaRecordButton
import com.example.ui.components.LiveHistogramOverlay
import com.example.ui.components.ProSliderRow
import com.example.ui.components.ViewfinderOverlayCanvas
import com.example.ui.components.formatShutterSpeed
import com.example.ui.components.formatTimecodeMs
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineCharcoal
import com.example.ui.theme.CineCrimson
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

private enum class ManualDialTab(val label: String) {
    NONE("Close"),
    ISO("ISO"),
    SHUTTER("SHUTTER"),
    FOCUS("FOCUS"),
    WB("WB"),
    EV("EV")
}

@Composable
fun CameraWorkspaceScreen(
    uiState: CineFlowUiState,
    viewModel: CineFlowViewModel,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var activeManualDial by remember { mutableStateOf(ManualDialTab.NONE) }
    var showCompareSlider by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CineObsidian)
    ) {
        // 1. Live GPU-Processed Camera2 Viewfinder
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                            viewModel.onPreviewSurfaceReady(Surface(st), w, h)
                        }

                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                            viewModel.onPreviewSurfaceReady(Surface(st), w, h)
                        }

                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            viewModel.onPreviewSurfaceDestroyed()
                            return true
                        }

                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                    }
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .testTag("camera_preview_surface")
                .pointerInput(uiState.portraitConfig.enabled, uiState.portraitConfig.subjectTrackingEnabled) {
                    detectTapGestures { offset ->
                        val nx = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        val ny = (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                        viewModel.onTapPreview(nx, ny)
                    }
                }
        )

        // 2. Grid, Tracking Boxes & Tap-to-Focus Reticle
        ViewfinderOverlayCanvas(
            showGrid = uiState.showGridOverlay,
            tapFocusPoint = uiState.manualSettings.tapFocusPoint,
            trackedSubjects = uiState.trackedSubjects,
            portraitEnabled = uiState.portraitConfig.enabled,
            modifier = Modifier.fillMaxSize()
        )

        // 3. Top Pro Telemetry HUD
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .align(Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TopTelemetryBar(
                uiState = uiState,
                onCycleResolution = {
                    val supported = uiState.capabilities.resolutionSupport
                    if (supported.isNotEmpty()) {
                        val idx = supported.indexOfFirst { it.resolution == uiState.recordingConfig.resolution }
                        val next = supported[(idx + 1) % supported.size]
                        val nextFps = if (next.supportedFps.contains(uiState.recordingConfig.fps)) {
                            uiState.recordingConfig.fps
                        } else next.supportedFps.firstOrNull() ?: 30
                        viewModel.updateRecordingConfig {
                            it.copy(resolution = next.resolution, fps = nextFps)
                        }
                    }
                },
                onCycleFps = {
                    val resSup = uiState.capabilities.resolutionSupport
                        .firstOrNull { it.resolution == uiState.recordingConfig.resolution }
                    val fpsList = resSup?.supportedFps ?: listOf(30)
                    val idx = fpsList.indexOf(uiState.recordingConfig.fps)
                    val nextFps = fpsList[(idx + 1) % fpsList.size]
                    viewModel.updateRecordingConfig { it.copy(fps = nextFps) }
                },
                onToggleProfile = {
                    val nextProfile = when (uiState.recordingConfig.colorProfile) {
                        ColorProfileMode.STANDARD -> ColorProfileMode.FLAT_LOG
                        ColorProfileMode.FLAT_LOG -> if (uiState.capabilities.supports10BitHlg) ColorProfileMode.HLG_10BIT else ColorProfileMode.STANDARD
                        ColorProfileMode.HLG_10BIT -> ColorProfileMode.STANDARD
                    }
                    viewModel.updateRecordingConfig { it.copy(colorProfile = nextProfile) }
                },
                onToggleCompare = {
                    showCompareSlider = !showCompareSlider
                    viewModel.setCompareSplit(if (showCompareSlider) 0.5f else 1.0f)
                },
                onOpenSettings = onOpenSettings
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                AudioLevelMeterBar(meter = uiState.audioMeter)
                if (uiState.showHistogramOverlay) {
                    LiveHistogramOverlay(
                        bins = uiState.histogramBins,
                        modifier = Modifier
                            .width(96.dp)
                            .height(44.dp)
                    )
                }
            }

            if (showCompareSlider) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CineObsidian.copy(alpha = 0.78f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("SPLIT", style = MaterialTheme.typography.labelSmall, color = CineAmber)
                    Spacer(Modifier.width(8.dp))
                    ProSliderRow(
                        label = "Graded | Original",
                        valueText = "${(uiState.compareSplitX * 100).toInt()}%",
                        value = uiState.compareSplitX,
                        valueRange = 0.1f..0.95f,
                        testTag = "compare_split_slider",
                        onValueChange = { viewModel.setCompareSplit(it) }
                    )
                }
            }
        }

        // 4. Bottom Pro Controls + Drawers
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Drawer for Portrait / LUT Studio / Color Grade
            AnimatedVisibility(
                visible = uiState.activeSection == StudioSection.PORTRAIT ||
                    uiState.activeSection == StudioSection.LUT_STUDIO ||
                    uiState.activeSection == StudioSection.COLOR_GRADING,
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut()
            ) {
                when (uiState.activeSection) {
                    StudioSection.PORTRAIT -> PortraitStudioDrawer(
                        uiState = uiState,
                        viewModel = viewModel,
                        onClose = { viewModel.switchSection(StudioSection.CAMERA) }
                    )
                    StudioSection.LUT_STUDIO -> LutStudioDrawer(
                        uiState = uiState,
                        viewModel = viewModel,
                        onClose = { viewModel.switchSection(StudioSection.CAMERA) }
                    )
                    StudioSection.COLOR_GRADING -> ColorGradeAndLensDrawer(
                        uiState = uiState,
                        viewModel = viewModel,
                        onClose = { viewModel.switchSection(StudioSection.CAMERA) }
                    )
                    else -> Unit
                }
            }

            // Active Manual Exposure / Focus Dial Panel
            AnimatedVisibility(visible = activeManualDial != ManualDialTab.NONE && uiState.activeSection == StudioSection.CAMERA) {
                ManualParameterPanel(
                    tab = activeManualDial,
                    uiState = uiState,
                    viewModel = viewModel,
                    onDismiss = { activeManualDial = ManualDialTab.NONE }
                )
            }

            // Zoom Pills + Manual Parameter Bar (visible in Camera mode)
            if (uiState.activeSection == StudioSection.CAMERA) {
                ZoomSelectorRow(
                    minZoom = uiState.capabilities.minZoom,
                    maxZoom = uiState.capabilities.maxZoom,
                    currentZoom = uiState.manualSettings.zoomRatio,
                    onSelectZoom = { z ->
                        viewModel.updateManualSettings { it.copy(zoomRatio = z) }
                    }
                )

                ManualHudBar(
                    uiState = uiState,
                    activeTab = activeManualDial,
                    onSelectTab = { tab ->
                        activeManualDial = if (activeManualDial == tab) ManualDialTab.NONE else tab
                    }
                )
            }

            // Primary Transport Row: Gallery Thumb | Photo/Video + Record | Flip Camera
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Gallery button
                Box(
                    modifier = Modifier
                        .testTag("gallery_nav_button")
                        .size(50.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CineSurfaceElevated.copy(alpha = 0.85f))
                        .border(1.dp, CineBorder, RoundedCornerShape(14.dp))
                        .clickable(enabled = !uiState.isRecording, onClick = onOpenGallery),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = "Open Gallery",
                        tint = if (uiState.isRecording) CineSlate else CineWhite
                    )
                }

                // Mode Switch + Shutter/Record
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(CineObsidian.copy(alpha = 0.72f))
                            .border(1.dp, CineBorder, RoundedCornerShape(20.dp))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CineChip(
                            label = "VIDEO",
                            selected = uiState.captureMode == CaptureMode.VIDEO,
                            enabled = !uiState.isRecording,
                            testTag = "mode_video_chip",
                            onClick = { viewModel.setCaptureMode(CaptureMode.VIDEO) }
                        )
                        CineChip(
                            label = "PHOTO",
                            selected = uiState.captureMode == CaptureMode.PHOTO,
                            enabled = !uiState.isRecording,
                            testTag = "mode_photo_chip",
                            onClick = { viewModel.setCaptureMode(CaptureMode.PHOTO) }
                        )
                    }

                    CinemaRecordButton(
                        isVideoMode = uiState.captureMode == CaptureMode.VIDEO,
                        isRecording = uiState.isRecording,
                        enabled = uiState.permissionsGranted,
                        onClick = { viewModel.onShutterAction() }
                    )
                }

                // Front/Rear Switch
                Box(
                    modifier = Modifier
                        .testTag("flip_camera_button")
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(CineSurfaceElevated.copy(alpha = 0.85f))
                        .border(1.dp, CineBorder, CircleShape)
                        .clickable(enabled = !uiState.isRecording) { viewModel.toggleFrontBackCamera() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Cameraswitch,
                        contentDescription = "Switch Front/Rear Camera",
                        tint = if (uiState.isRecording) CineSlate else CineWhite
                    )
                }
            }

            // Studio Section Quick Switcher (Camera, Portrait, LUT Studio, Color Grade, Gallery, Settings)
            StudioSectionBottomStrip(
                activeSection = uiState.activeSection,
                portraitActive = uiState.portraitConfig.enabled,
                lutActive = uiState.activeLut != null,
                isRecording = uiState.isRecording,
                onSelectSection = { section ->
                    when (section) {
                        StudioSection.GALLERY -> onOpenGallery()
                        StudioSection.SETTINGS -> onOpenSettings()
                        else -> {
                            val target = if (uiState.activeSection == section && section != StudioSection.CAMERA) {
                                StudioSection.CAMERA
                            } else section
                            viewModel.switchSection(target)
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun TopTelemetryBar(
    uiState: CineFlowUiState,
    onCycleResolution: () -> Unit,
    onCycleFps: () -> Unit,
    onToggleProfile: () -> Unit,
    onToggleCompare: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CineObsidian.copy(alpha = 0.78f))
            .border(1.dp, CineBorder.copy(alpha = 0.75f), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left: REC / STBY + Timecode
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (uiState.isRecording) CineCrimson else CineEmerald)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (uiState.isRecording) formatTimecodeMs(uiState.recordingElapsedMs) else "STBY",
                style = MaterialTheme.typography.labelLarge,
                color = if (uiState.isRecording) CineCrimson else CineWhite
            )
        }

        // Center: Format + Profile pills
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = uiState.recordingConfig.resolution.label,
                style = MaterialTheme.typography.labelMedium,
                color = CineWhite,
                modifier = Modifier
                    .testTag("hud_resolution_pill")
                    .clip(RoundedCornerShape(6.dp))
                    .background(CineSurfaceElevated)
                    .clickable(enabled = !uiState.isRecording, onClick = onCycleResolution)
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            )
            Text(
                text = "${uiState.recordingConfig.fps}FPS",
                style = MaterialTheme.typography.labelMedium,
                color = CineAmber,
                modifier = Modifier
                    .testTag("hud_fps_pill")
                    .clip(RoundedCornerShape(6.dp))
                    .background(CineSurfaceElevated)
                    .clickable(enabled = !uiState.isRecording, onClick = onCycleFps)
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            )
            Text(
                text = uiState.recordingConfig.colorProfile.shortLabel,
                style = MaterialTheme.typography.labelMedium,
                color = if (uiState.recordingConfig.colorProfile != ColorProfileMode.STANDARD) CineCyan else CineSilver,
                modifier = Modifier
                    .testTag("hud_profile_pill")
                    .clip(RoundedCornerShape(6.dp))
                    .background(CineSurfaceElevated)
                    .clickable(enabled = !uiState.isRecording, onClick = onToggleProfile)
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            )
        }

        // Right: Battery + Storage + Compare + Settings
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (uiState.telemetry.isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
                contentDescription = "Battery",
                tint = if (uiState.telemetry.batteryPercent < 20) CineCrimson else CineEmerald,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "${uiState.telemetry.batteryPercent}%",
                style = MaterialTheme.typography.labelSmall,
                color = CineSilver
            )
            Text(
                text = "${String.format("%.1f", uiState.telemetry.availableStorageGb)}G",
                style = MaterialTheme.typography.labelSmall,
                color = CineSlate
            )
            IconButton(
                onClick = onToggleCompare,
                modifier = Modifier
                    .size(32.dp)
                    .testTag("hud_compare_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Compare,
                    contentDescription = "Compare Before/After",
                    tint = if (uiState.compareSplitX < 0.99f) CineAmber else CineSilver,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .size(32.dp)
                    .testTag("hud_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Settings",
                    tint = CineWhite,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun ZoomSelectorRow(
    minZoom: Float,
    maxZoom: Float,
    currentZoom: Float,
    onSelectZoom: (Float) -> Unit
) {
    val stops = remember(minZoom, maxZoom) {
        listOf(0.5f, 1.0f, 2.0f, 3.0f, 5.0f).filter { it in minZoom..maxZoom }.ifEmpty { listOf(1.0f) }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(18.dp))
                .background(CineObsidian.copy(alpha = 0.72f))
                .border(1.dp, CineBorder.copy(alpha = 0.65f), RoundedCornerShape(18.dp))
                .padding(horizontal = 6.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            stops.forEach { z ->
                val isSelected = kotlin.math.abs(currentZoom - z) < 0.12f
                Text(
                    text = if (z < 1f) "${z}x" else "${z.toInt()}x",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isSelected) CineAmber else CineSilver,
                    modifier = Modifier
                        .testTag("zoom_${z}_button")
                        .clip(CircleShape)
                        .background(if (isSelected) CineAmber.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable { onSelectZoom(z) }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
private fun ManualHudBar(
    uiState: CineFlowUiState,
    activeTab: ManualDialTab,
    onSelectTab: (ManualDialTab) -> Unit
) {
    val caps = uiState.capabilities
    val m = uiState.manualSettings
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CineObsidian.copy(alpha = 0.78f))
            .border(1.dp, CineBorder.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ManualReadoutPill(
            title = "ISO",
            value = if (!caps.hasManualSensor) "UNSUP" else if (m.isManualIso) "${m.iso}" else "AUTO",
            selected = activeTab == ManualDialTab.ISO,
            supported = caps.hasManualSensor,
            testTag = "manual_iso_pill",
            onClick = { onSelectTab(ManualDialTab.ISO) }
        )
        ManualReadoutPill(
            title = "SHUT",
            value = if (!caps.hasManualSensor) "UNSUP" else if (m.isManualShutter) formatShutterSpeed(m.shutterSpeedNs) else "AUTO",
            selected = activeTab == ManualDialTab.SHUTTER,
            supported = caps.hasManualSensor,
            testTag = "manual_shutter_pill",
            onClick = { onSelectTab(ManualDialTab.SHUTTER) }
        )
        ManualReadoutPill(
            title = "EV",
            value = String.format("%+.1f", m.exposureCompensationIndex * caps.exposureCompStep),
            selected = activeTab == ManualDialTab.EV,
            supported = caps.exposureCompRange.first < caps.exposureCompRange.last,
            testTag = "manual_ev_pill",
            onClick = { onSelectTab(ManualDialTab.EV) }
        )
        ManualReadoutPill(
            title = "FOCUS",
            value = if (!caps.supportsManualFocus) "AF ONLY" else if (m.isManualFocus) "${(m.focusDistanceNormalized * 100).toInt()}%" else "AF-C",
            selected = activeTab == ManualDialTab.FOCUS,
            supported = caps.supportsManualFocus,
            testTag = "manual_focus_pill",
            onClick = { onSelectTab(ManualDialTab.FOCUS) }
        )
        ManualReadoutPill(
            title = "WB",
            value = if (!caps.supportsManualWhiteBalance) "AWB" else if (m.isManualWhiteBalance) "${m.whiteBalanceKelvin}K" else "AUTO",
            selected = activeTab == ManualDialTab.WB,
            supported = caps.supportsManualWhiteBalance,
            testTag = "manual_wb_pill",
            onClick = { onSelectTab(ManualDialTab.WB) }
        )
    }
}

@Composable
private fun ManualReadoutPill(
    title: String,
    value: String,
    selected: Boolean,
    supported: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .testTag(testTag)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) CineAmber.copy(alpha = 0.2f) else CineSurfaceElevated.copy(alpha = 0.7f))
            .border(1.dp, if (selected) CineAmber else CineBorder.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, style = MaterialTheme.typography.labelSmall, color = CineSlate)
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = if (!supported) CineSlate else if (selected) CineAmber else CineWhite
        )
    }
}

@Composable
private fun ManualParameterPanel(
    tab: ManualDialTab,
    uiState: CineFlowUiState,
    viewModel: CineFlowViewModel,
    onDismiss: () -> Unit
) {
    val caps = uiState.capabilities
    val m = uiState.manualSettings
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(CineCharcoal.copy(alpha = 0.92f))
            .border(1.dp, CineBorder, RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("MANUAL ${tab.label}", style = MaterialTheme.typography.titleSmall, color = CineAmber)
            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Close manual dial", tint = CineSilver)
            }
        }

        when (tab) {
            ManualDialTab.ISO -> {
                if (!caps.hasManualSensor || caps.isoRange == null) {
                    Text("Manual ISO is unsupported on this Camera2 sensor (${caps.hardwareLevelLabel}).", color = CineWarning, style = MaterialTheme.typography.bodyMedium)
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Auto ISO", style = MaterialTheme.typography.bodyMedium, color = CineWhite)
                        Switch(
                            checked = !m.isManualIso,
                            onCheckedChange = { auto -> viewModel.updateManualSettings { it.copy(isManualIso = !auto) } }
                        )
                    }
                    ProSliderRow(
                        label = "Sensor Sensitivity",
                        valueText = "ISO ${m.iso}",
                        value = m.iso.toFloat(),
                        valueRange = caps.isoRange.first.toFloat()..caps.isoRange.last.toFloat(),
                        enabled = m.isManualIso,
                        testTag = "iso_slider",
                        onValueChange = { v -> viewModel.updateManualSettings { it.copy(isManualIso = true, iso = v.roundToInt()) } }
                    )
                }
            }
            ManualDialTab.SHUTTER -> {
                if (!caps.hasManualSensor || caps.exposureTimeRangeNs == null) {
                    Text("Manual Shutter Speed is unsupported on this Camera2 sensor.", color = CineWarning, style = MaterialTheme.typography.bodyMedium)
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Auto Shutter", style = MaterialTheme.typography.bodyMedium, color = CineWhite)
                        Switch(
                            checked = !m.isManualShutter,
                            onCheckedChange = { auto -> viewModel.updateManualSettings { it.copy(isManualShutter = !auto) } }
                        )
                    }
                    val presets = listOf(24, 48, 60, 100, 120, 250, 500, 1000)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(presets) { denom ->
                            val ns = (1_000_000_000L / denom).coerceIn(caps.exposureTimeRangeNs.first, caps.exposureTimeRangeNs.last)
                            CineChip(
                                label = "1/$denom",
                                selected = m.isManualShutter && kotlin.math.abs(m.shutterSpeedNs - ns) < 400_000L,
                                testTag = "shutter_preset_$denom",
                                onClick = { viewModel.updateManualSettings { it.copy(isManualShutter = true, shutterSpeedNs = ns) } }
                            )
                        }
                    }
                }
            }
            ManualDialTab.EV -> {
                val range = caps.exposureCompRange
                if (range.first >= range.last) {
                    Text("Exposure compensation is unsupported.", color = CineWarning, style = MaterialTheme.typography.bodyMedium)
                } else {
                    ProSliderRow(
                        label = "Exposure Compensation",
                        valueText = String.format("%+.2f EV", m.exposureCompensationIndex * caps.exposureCompStep),
                        value = m.exposureCompensationIndex.toFloat(),
                        valueRange = range.first.toFloat()..range.last.toFloat(),
                        testTag = "ev_slider",
                        onValueChange = { v -> viewModel.updateManualSettings { it.copy(exposureCompensationIndex = v.roundToInt()) } }
                    )
                }
            }
            ManualDialTab.FOCUS -> {
                if (!caps.supportsManualFocus) {
                    Text("Manual Focus Distance is unsupported on this lens.", color = CineWarning, style = MaterialTheme.typography.bodyMedium)
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Continuous Autofocus (AF-C)", style = MaterialTheme.typography.bodyMedium, color = CineWhite)
                        Switch(
                            checked = !m.isManualFocus,
                            onCheckedChange = { af -> viewModel.updateManualSettings { it.copy(isManualFocus = !af) } }
                        )
                    }
                    ProSliderRow(
                        label = "Focus Distance (Infinity → Macro)",
                        valueText = "${(m.focusDistanceNormalized * 100).toInt()}%",
                        value = m.focusDistanceNormalized,
                        valueRange = 0f..1f,
                        enabled = m.isManualFocus,
                        testTag = "focus_distance_slider",
                        onValueChange = { v -> viewModel.updateManualSettings { it.copy(isManualFocus = true, focusDistanceNormalized = v) } }
                    )
                }
            }
            ManualDialTab.WB -> {
                if (!caps.supportsManualWhiteBalance) {
                    Text("Manual Kelvin White Balance requires MANUAL_POST_PROCESSING.", color = CineWarning, style = MaterialTheme.typography.bodyMedium)
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Auto White Balance", style = MaterialTheme.typography.bodyMedium, color = CineWhite)
                        Switch(
                            checked = !m.isManualWhiteBalance,
                            onCheckedChange = { awb -> viewModel.updateManualSettings { it.copy(isManualWhiteBalance = !awb) } }
                        )
                    }
                    ProSliderRow(
                        label = "Color Temperature",
                        valueText = "${m.whiteBalanceKelvin}K",
                        value = m.whiteBalanceKelvin.toFloat(),
                        valueRange = 2400f..9000f,
                        enabled = m.isManualWhiteBalance,
                        testTag = "wb_kelvin_slider",
                        onValueChange = { v -> viewModel.updateManualSettings { it.copy(isManualWhiteBalance = true, whiteBalanceKelvin = v.roundToInt()) } }
                    )
                }
            }
            ManualDialTab.NONE -> Unit
        }
    }
}

@Composable
private fun PortraitStudioDrawer(
    uiState: CineFlowUiState,
    viewModel: CineFlowViewModel,
    onClose: () -> Unit
) {
    val p = uiState.portraitConfig
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 340.dp)
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(CineCharcoal.copy(alpha = 0.94f))
            .border(1.dp, CineBorder, RoundedCornerShape(18.dp))
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("REAL-TIME PORTRAIT ENGINE", style = MaterialTheme.typography.titleSmall, color = CineCyan)
                Text(
                    text = if (uiState.capabilities.supportsHardwareDepth) {
                        "Hardware Depth + ML Segmentation Pipeline"
                    } else {
                        "ML Kit Stream Segmentation + Temporal Filter"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = CineSilver
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = p.enabled,
                    onCheckedChange = { enabled -> viewModel.updatePortraitConfig { it.copy(enabled = enabled) } },
                    modifier = Modifier.testTag("portrait_enable_switch"),
                    colors = SwitchDefaults.colors(checkedThumbColor = CineObsidian, checkedTrackColor = CineCyan)
                )
                IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close Portrait Drawer", tint = CineSilver)
                }
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(BokehStyle.entries) { style ->
                CineChip(
                    label = style.label,
                    selected = p.bokehStyle == style,
                    enabled = p.enabled,
                    accentColor = CineCyan,
                    testTag = "bokeh_style_${style.name.lowercase()}",
                    onClick = { viewModel.updatePortraitConfig { it.copy(bokehStyle = style) } }
                )
            }
        }

        ProSliderRow(
            label = "Bokeh Intensity",
            valueText = "${(p.blurIntensity * 100).toInt()}%",
            value = p.blurIntensity,
            valueRange = 0f..1f,
            enabled = p.enabled,
            accentColor = CineCyan,
            testTag = "portrait_blur_slider",
            onValueChange = { v -> viewModel.updatePortraitConfig { it.copy(blurIntensity = v) } }
        )

        ProSliderRow(
            label = "Simulated Depth (Aperture)",
            valueText = "f/${String.format("%.1f", p.apertureFStop)}",
            value = p.apertureFStop,
            valueRange = 1.4f..11f,
            enabled = p.enabled,
            accentColor = CineCyan,
            testTag = "portrait_fstop_slider",
            onValueChange = { v -> viewModel.updatePortraitConfig { it.copy(apertureFStop = v) } }
        )

        ProSliderRow(
            label = "Edge Refinement (Hair/Body)",
            valueText = "${(p.edgeRefinement * 100).toInt()}%",
            value = p.edgeRefinement,
            valueRange = 0f..1f,
            enabled = p.enabled,
            accentColor = CineCyan,
            testTag = "portrait_edge_slider",
            onValueChange = { v -> viewModel.updatePortraitConfig { it.copy(edgeRefinement = v) } }
        )

        ProSliderRow(
            label = "Temporal Consistency (Anti-Flicker)",
            valueText = "${(p.temporalSmoothing * 100).toInt()}%",
            value = p.temporalSmoothing,
            valueRange = 0.1f..0.88f,
            enabled = p.enabled,
            accentColor = CineCyan,
            testTag = "portrait_temporal_slider",
            onValueChange = { v -> viewModel.updatePortraitConfig { it.copy(temporalSmoothing = v) } }
        )

        ProSliderRow(
            label = "Focus Rack Transition Speed",
            valueText = "${(p.focusTransitionSpeed * 100).toInt()}%",
            value = p.focusTransitionSpeed,
            valueRange = 0.1f..1f,
            enabled = p.enabled,
            accentColor = CineCyan,
            testTag = "portrait_rack_slider",
            onValueChange = { v -> viewModel.updatePortraitConfig { it.copy(focusTransitionSpeed = v) } }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Subject Tracking (Tap Box to Lock)", style = MaterialTheme.typography.bodyMedium, color = CineSilver)
            Switch(
                checked = p.subjectTrackingEnabled,
                enabled = p.enabled,
                onCheckedChange = { en -> viewModel.updatePortraitConfig { it.copy(subjectTrackingEnabled = en) } }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Save Mask Data for Post-Edit Blur", style = MaterialTheme.typography.bodyMedium, color = CineSilver)
            Switch(
                checked = uiState.recordingConfig.recordPortraitMaskSidecar,
                enabled = !uiState.isRecording,
                onCheckedChange = { en -> viewModel.updateRecordingConfig { it.copy(recordPortraitMaskSidecar = en) } }
            )
        }
    }
}

@Composable
private fun LutStudioDrawer(
    uiState: CineFlowUiState,
    viewModel: CineFlowViewModel,
    onClose: () -> Unit
) {
    var selectedCategory by remember { mutableStateOf(LutCategory.CINEMATIC) }
    val cubeImporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importCubeLut(uri, selectedCategory)
        }
    }

    val categoryLuts = remember(uiState.availableLuts, selectedCategory) {
        uiState.availableLuts.filter { it.category == selectedCategory }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 330.dp)
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(CineCharcoal.copy(alpha = 0.94f))
            .border(1.dp, CineBorder, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("3D LUT STUDIO (.CUBE)", style = MaterialTheme.typography.titleSmall, color = CineAmber)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                CineChip(
                    label = "Import .cube",
                    selected = false,
                    testTag = "import_cube_lut_button",
                    onClick = { cubeImporter.launch(arrayOf("*/*")) }
                )
                CineChip(
                    label = "Bypass",
                    selected = uiState.activeLut == null,
                    testTag = "bypass_lut_button",
                    onClick = { viewModel.selectLut(null) }
                )
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close LUT Studio", tint = CineSilver)
                }
            }
        }

        // 8 Required Categories
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(LutCategory.entries) { cat ->
                CineChip(
                    label = cat.displayName,
                    selected = selectedCategory == cat,
                    testTag = "lut_cat_${cat.name.lowercase()}",
                    onClick = { selectedCategory = cat }
                )
            }
        }

        // LUTs in selected category
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(categoryLuts, key = { it.id }) { lut ->
                val isSelected = uiState.activeLut?.id == lut.id
                Column(
                    modifier = Modifier
                        .testTag("lut_item_${lut.id}")
                        .width(134.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) CineAmber.copy(alpha = 0.2f) else CineSurfaceElevated)
                        .border(1.dp, if (isSelected) CineAmber else CineBorder, RoundedCornerShape(12.dp))
                        .clickable { viewModel.selectLut(if (isSelected) null else lut) }
                        .padding(10.dp)
                ) {
                    Text(
                        text = lut.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isSelected) CineAmber else CineWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${lut.size}³ ${if (lut.isBuiltIn) "Built-in" else "Imported"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = CineSlate
                    )
                }
            }
        }

        ProSliderRow(
            label = "LUT Intensity",
            valueText = "${(uiState.lutIntensity * 100).toInt()}%",
            value = uiState.lutIntensity,
            valueRange = 0f..1f,
            enabled = uiState.activeLut != null,
            testTag = "lut_intensity_slider",
            onValueChange = { viewModel.updateLutIntensity(it) }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Bake LUT into Recorded File", style = MaterialTheme.typography.bodyMedium, color = CineWhite)
                Text(
                    text = if (uiState.recordingConfig.applyLutToRecording) "Recording graded look directly" else "Preview only — preserves clean Flat/original footage",
                    style = MaterialTheme.typography.labelSmall,
                    color = CineSlate
                )
            }
            Switch(
                checked = uiState.recordingConfig.applyLutToRecording,
                enabled = !uiState.isRecording,
                onCheckedChange = { bake -> viewModel.updateRecordingConfig { it.copy(applyLutToRecording = bake) } },
                modifier = Modifier.testTag("bake_lut_switch")
            )
        }
    }
}

@Composable
private fun ColorGradeAndLensDrawer(
    uiState: CineFlowUiState,
    viewModel: CineFlowViewModel,
    onClose: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Color (13), 1 = Lens, 2 = Presets
    var showSaveDialog by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = CineSurface,
            title = { Text("Save Look Preset", color = CineWhite) },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text("Preset Name") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveGradePreset(presetName)
                        presetName = ""
                        showSaveDialog = false
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 350.dp)
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(CineCharcoal.copy(alpha = 0.94f))
            .border(1.dp, CineBorder, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CineChip("Color (13)", selected = selectedTab == 0, testTag = "grade_tab_color") { selectedTab = 0 }
                CineChip("Lens FX", selected = selectedTab == 1, testTag = "grade_tab_lens") { selectedTab = 1 }
                CineChip("Presets", selected = selectedTab == 2, testTag = "grade_tab_presets") { selectedTab = 2 }
            }
            Row {
                IconButton(
                    onClick = { viewModel.resetColorGrade() },
                    modifier = Modifier.size(32.dp).testTag("reset_grade_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reset Grade", tint = CineSilver)
                }
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close Grading", tint = CineSilver)
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            when (selectedTab) {
                0 -> {
                    val g = uiState.colorGrade
                    ProSliderRow("Exposure", String.format("%+.2f EV", g.exposure), g.exposure, -2f..2f, testTag = "grade_exposure") { v ->
                        viewModel.updateColorGrade { it.copy(exposure = v) }
                    }
                    ProSliderRow("Contrast", String.format("%.2f", g.contrast), g.contrast, 0.5f..1.6f, testTag = "grade_contrast") { v ->
                        viewModel.updateColorGrade { it.copy(contrast = v) }
                    }
                    ProSliderRow("Saturation", String.format("%.2f", g.saturation), g.saturation, 0f..2f, testTag = "grade_saturation") { v ->
                        viewModel.updateColorGrade { it.copy(saturation = v) }
                    }
                    ProSliderRow("Temperature", String.format("%+.2f", g.temperature), g.temperature, -1f..1f, testTag = "grade_temperature") { v ->
                        viewModel.updateColorGrade { it.copy(temperature = v) }
                    }
                    ProSliderRow("Tint", String.format("%+.2f", g.tint), g.tint, -1f..1f, testTag = "grade_tint") { v ->
                        viewModel.updateColorGrade { it.copy(tint = v) }
                    }
                    ProSliderRow("Highlights", String.format("%+.2f", g.highlights), g.highlights, -1f..1f, testTag = "grade_highlights") { v ->
                        viewModel.updateColorGrade { it.copy(highlights = v) }
                    }
                    ProSliderRow("Shadows", String.format("%+.2f", g.shadows), g.shadows, -1f..1f, testTag = "grade_shadows") { v ->
                        viewModel.updateColorGrade { it.copy(shadows = v) }
                    }
                    ProSliderRow("Whites", String.format("%+.2f", g.whites), g.whites, -1f..1f, testTag = "grade_whites") { v ->
                        viewModel.updateColorGrade { it.copy(whites = v) }
                    }
                    ProSliderRow("Blacks", String.format("%+.2f", g.blacks), g.blacks, -1f..1f, testTag = "grade_blacks") { v ->
                        viewModel.updateColorGrade { it.copy(blacks = v) }
                    }
                    ProSliderRow("Vibrance", String.format("%+.2f", g.vibrance), g.vibrance, -1f..1f, testTag = "grade_vibrance") { v ->
                        viewModel.updateColorGrade { it.copy(vibrance = v) }
                    }
                    ProSliderRow("Sharpness", "${(g.sharpness * 100).toInt()}%", g.sharpness, 0f..1f, testTag = "grade_sharpness") { v ->
                        viewModel.updateColorGrade { it.copy(sharpness = v) }
                    }
                    ProSliderRow("Fade", "${(g.fade * 100).toInt()}%", g.fade, 0f..0.4f, testTag = "grade_fade") { v ->
                        viewModel.updateColorGrade { it.copy(fade = v) }
                    }
                    ProSliderRow("Vignette", "${(g.vignette * 100).toInt()}%", g.vignette, 0f..1f, testTag = "grade_vignette") { v ->
                        viewModel.updateColorGrade { it.copy(vignette = v) }
                    }
                }
                1 -> {
                    val l = uiState.lensEffects
                    Text(
                        text = "Hardware Optical: OIS (${if (uiState.capabilities.supportsOis) "Active/Avail" else "Unsupported"}) • Digital GPU Simulation below:",
                        style = MaterialTheme.typography.labelSmall,
                        color = CineCyan
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Anamorphic 2.39:1 + Flare (Digital)", style = MaterialTheme.typography.bodyMedium, color = CineWhite)
                        Switch(
                            checked = l.anamorphicEnabled,
                            onCheckedChange = { en -> viewModel.updateLensEffects { it.copy(anamorphicEnabled = en) } },
                            modifier = Modifier.testTag("lens_anamorphic_switch")
                        )
                    }
                    ProSliderRow("Anamorphic Flare & Matte", "${(l.anamorphicIntensity * 100).toInt()}%", l.anamorphicIntensity, 0f..1f, enabled = l.anamorphicEnabled, testTag = "lens_anamorphic_slider") { v ->
                        viewModel.updateLensEffects { it.copy(anamorphicIntensity = v) }
                    }
                    ProSliderRow("Lens Distortion Correction", String.format("%+.2f", l.distortionCorrection), l.distortionCorrection, -0.5f..0.5f, testTag = "lens_distortion_slider") { v ->
                        viewModel.updateLensEffects { it.copy(distortionCorrection = v) }
                    }
                    ProSliderRow("Film Grain (Digital)", "${(l.filmGrain * 100).toInt()}%", l.filmGrain, 0f..1f, testTag = "lens_grain_slider") { v ->
                        viewModel.updateLensEffects { it.copy(filmGrain = v) }
                    }
                    ProSliderRow("Subtle Halation (Digital)", "${(l.halation * 100).toInt()}%", l.halation, 0f..1f, testTag = "lens_halation_slider") { v ->
                        viewModel.updateLensEffects { it.copy(halation = v) }
                    }
                    ProSliderRow("Optical Edge Vignette", "${(l.lensVignette * 100).toInt()}%", l.lensVignette, 0f..1f, testTag = "lens_vignette_slider") { v ->
                        viewModel.updateLensEffects { it.copy(lensVignette = v) }
                    }
                    ProSliderRow("Chromatic Aberration (Digital)", "${(l.chromaticAberration * 100).toInt()}%", l.chromaticAberration, 0f..1f, testTag = "lens_ca_slider") { v ->
                        viewModel.updateLensEffects { it.copy(chromaticAberration = v) }
                    }
                }
                2 -> {
                    Button(
                        onClick = { showSaveDialog = true },
                        modifier = Modifier.fillMaxWidth().testTag("save_preset_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineObsidian)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Save Current LUT + Grade as Preset")
                    }
                    if (uiState.savedPresets.isEmpty()) {
                        Text(
                            text = "No custom presets saved yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CineSlate,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    } else {
                        uiState.savedPresets.forEach { preset ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CineSurfaceElevated)
                                    .clickable { viewModel.applyGradePreset(preset) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(preset.name, style = MaterialTheme.typography.bodyMedium, color = CineWhite)
                                IconButton(onClick = { viewModel.deletePreset(preset.id) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete preset", tint = CineSlate)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioSectionBottomStrip(
    activeSection: StudioSection,
    portraitActive: Boolean,
    lutActive: Boolean,
    isRecording: Boolean,
    onSelectSection: (StudioSection) -> Unit
) {
    val items = listOf(
        Triple(StudioSection.CAMERA, "Camera", Icons.Default.Videocam),
        Triple(StudioSection.PORTRAIT, "Portrait", Icons.Default.LensBlur),
        Triple(StudioSection.LUT_STUDIO, "LUTs", Icons.Default.Filter),
        Triple(StudioSection.COLOR_GRADING, "Grade", Icons.Default.Tune),
        Triple(StudioSection.GALLERY, "Gallery", Icons.Default.PhotoLibrary),
        Triple(StudioSection.SETTINGS, "Settings", Icons.Default.Settings)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(CineObsidian.copy(alpha = 0.85f))
            .border(1.dp, CineBorder.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        items.forEach { (section, label, icon) ->
            val selected = activeSection == section
            val dotActive = (section == StudioSection.PORTRAIT && portraitActive) ||
                (section == StudioSection.LUT_STUDIO && lutActive)
            val tint = when {
                selected -> CineAmber
                dotActive -> CineCyan
                else -> CineSilver
            }
            val enabled = !isRecording || (section != StudioSection.GALLERY && section != StudioSection.SETTINGS)

            Column(
                modifier = Modifier
                    .testTag("nav_${section.name.lowercase()}")
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) CineAmber.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable(enabled = enabled) { onSelectSection(section) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(icon, contentDescription = label, tint = if (enabled) tint else CineSlate.copy(alpha = 0.4f), modifier = Modifier.size(18.dp))
                Text(label, style = MaterialTheme.typography.labelSmall, color = if (enabled) tint else CineSlate.copy(alpha = 0.4f))
            }
        }
    }
}
