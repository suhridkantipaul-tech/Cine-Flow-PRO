package com.example.ui.screens

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.LensBlur
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.core.model.LutCategory
import com.example.core.model.VideoClipItem
import com.example.gallery.CineMedia3GlEffect
import com.example.ui.components.CineChip
import com.example.ui.components.ProSliderRow
import com.example.ui.components.formatTimecodeMs
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineCharcoal
import com.example.ui.theme.CineCyan
import com.example.ui.theme.CineEmerald
import com.example.ui.theme.CineObsidian
import com.example.ui.theme.CineSilver
import com.example.ui.theme.CineSlate
import com.example.ui.theme.CineSurface
import com.example.ui.theme.CineSurfaceElevated
import com.example.ui.theme.CineWarning
import com.example.ui.theme.CineWhite
import com.example.ui.viewmodel.GalleryEditorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun GalleryScreen(
    clips: List<VideoClipItem>,
    onBack: () -> Unit,
    onOpenClip: (Long) -> Unit,
    onImportExternalVideo: (Uri) -> Unit,
    onDeleteClip: (Long) -> Unit
) {
    BackHandler(onBack = onBack)

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onImportExternalVideo(uri)
    }

    Scaffold(
        containerColor = CineObsidian,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("gallery_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Camera", tint = CineWhite)
                    }
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text("GALLERY & CLIPS", style = MaterialTheme.typography.titleMedium, color = CineWhite)
                        Text("${clips.size} clips recorded or imported", style = MaterialTheme.typography.labelSmall, color = CineSlate)
                    }
                }
                OutlinedButton(
                    onClick = {
                        videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                    modifier = Modifier.testTag("import_video_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Import Clip", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    ) { innerPadding ->
        if (clips.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Default.Movie, contentDescription = null, tint = CineSlate, modifier = Modifier.size(56.dp))
                    Text("No Cinema Clips Yet", style = MaterialTheme.typography.titleMedium, color = CineWhite)
                    Text(
                        text = "Record video in Camera2 mode or import a video using the Android Photo Picker to grade with 3D LUTs and export.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CineSlate
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 180.dp),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 24.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(clips, key = { it.id }) { clip ->
                    GalleryClipCard(
                        clip = clip,
                        onClick = { onOpenClip(clip.id) },
                        onDelete = { onDeleteClip(clip.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun GalleryClipCard(
    clip: VideoClipItem,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(initialValue = null, clip.mediaStoreUri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(context, Uri.parse(clip.mediaStoreUri))
                val bmp = retriever.getFrameAtTime(200_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                retriever.release()
                bmp
            }.getOrNull()
        }
    }

    Column(
        modifier = Modifier
            .testTag("clip_card_${clip.id}")
            .clip(RoundedCornerShape(14.dp))
            .background(CineSurface)
            .border(1.dp, CineBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(CineCharcoal)
        ) {
            if (thumb != null) {
                Image(
                    bitmap = thumb!!.asImageBitmap(),
                    contentDescription = clip.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Movie,
                    contentDescription = null,
                    tint = CineSlate,
                    modifier = Modifier.align(Alignment.Center).size(32.dp)
                )
            }
            Text(
                text = formatTimecodeMs(clip.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = CineWhite,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(CineObsidian.copy(alpha = 0.78f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
            if (clip.hasPortraitMaskData) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(CineCyan.copy(alpha = 0.85f))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.LensBlur, contentDescription = null, tint = CineObsidian, modifier = Modifier.size(11.dp))
                    Spacer(Modifier.width(2.dp))
                    Text("DEPTH", style = MaterialTheme.typography.labelSmall, color = CineObsidian)
                }
            }
        }
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = clip.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = CineWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDelete, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete clip", tint = CineSlate, modifier = Modifier.size(16.dp))
                }
            }
            Text(
                text = "${clip.width}×${clip.height} • ${clip.fps}fps • ${clip.codec}",
                style = MaterialTheme.typography.labelSmall,
                color = CineAmber,
                maxLines = 1
            )
            Text(
                text = "${clip.colorProfile} • ${clip.bitDepth}",
                style = MaterialTheme.typography.labelSmall,
                color = CineSlate,
                maxLines = 1
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun VideoEditorScreen(
    clipId: Long,
    supportsHevcExport: Boolean,
    onBack: () -> Unit,
    editorViewModel: GalleryEditorViewModel = viewModel()
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val uiState by editorViewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(clipId) {
        editorViewModel.loadClip(clipId)
    }

    val clip = uiState.clip
    var editorTab by remember { mutableIntStateOf(0) } // 0 = LUTs, 1 = Grade, 2 = Lens, 3 = Portrait/Info
    var useHevcExport by remember { mutableStateOf(false) }

    val exoPlayer = remember(clip?.id) {
        if (clip == null) null
        else ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
            setVideoEffects(
                listOf(
                    CineMedia3GlEffect(
                        stateRef = editorViewModel.effectStateRef,
                        maskSidecarPath = if (clip.hasPortraitMaskData) clip.maskSidecarPath else null
                    )
                )
            )
            setMediaItem(MediaItem.fromUri(Uri.parse(clip.mediaStoreUri)))
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer?.release()
        }
    }

    Scaffold(
        containerColor = CineObsidian,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("editor_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = CineWhite)
                    }
                    Column {
                        Text(
                            text = clip?.title ?: "Loading Clip...",
                            style = MaterialTheme.typography.titleSmall,
                            color = CineWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (clip != null) {
                            Text(
                                text = "${clip.width}×${clip.height} • ${clip.fps}fps • ${clip.colorProfile}",
                                style = MaterialTheme.typography.labelSmall,
                                color = CineSilver
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = {
                            val next = if (uiState.compareSplitX < 0.99f) 1.0f else 0.5f
                            editorViewModel.setCompareSplit(next)
                        },
                        modifier = Modifier.testTag("editor_compare_button")
                    ) {
                        Icon(
                            Icons.Default.Compare,
                            contentDescription = "Before/After Compare",
                            tint = if (uiState.compareSplitX < 0.99f) CineAmber else CineSilver
                        )
                    }
                    IconButton(
                        onClick = { editorViewModel.resetEdits() },
                        modifier = Modifier.testTag("editor_reset_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reset Edits", tint = CineSilver)
                    }
                    IconButton(
                        onClick = { editorViewModel.saveNonDestructiveEdits() },
                        modifier = Modifier.testTag("editor_save_edits_button")
                    ) {
                        Icon(Icons.Default.Save, contentDescription = "Save Non-Destructive Edits", tint = CineAmber)
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
        ) {
            // 1. Live Graded Video Player
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.44f)
                    .background(CineCharcoal)
            ) {
                if (exoPlayer != null) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                useController = true
                                player = exoPlayer
                            }
                        },
                        update = { view ->
                            if (view.player !== exoPlayer) view.player = exoPlayer
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Status / Export Progress
            if (uiState.isExporting) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CineSurfaceElevated)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Exporting via Media3 Transformer... ${uiState.exportProgress}%", style = MaterialTheme.typography.labelMedium, color = CineAmber)
                        Text(
                            "Cancel",
                            style = MaterialTheme.typography.labelMedium,
                            color = CineSlate,
                            modifier = Modifier.clickable { editorViewModel.cancelExport() }
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { uiState.exportProgress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = CineAmber
                    )
                }
            } else if (uiState.statusMessage != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CineEmerald.copy(alpha = 0.16f))
                        .clickable { editorViewModel.clearStatus() }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(uiState.statusMessage!!, style = MaterialTheme.typography.labelMedium, color = CineEmerald)
                    Text("DISMISS", style = MaterialTheme.typography.labelSmall, color = CineSilver)
                }
            }

            // 2. Editor Tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CineChip("LUTs", editorTab == 0, testTag = "editor_tab_luts") { editorTab = 0 }
                CineChip("Color (13)", editorTab == 1, testTag = "editor_tab_color") { editorTab = 1 }
                CineChip("Lens FX", editorTab == 2, testTag = "editor_tab_lens") { editorTab = 2 }
                CineChip("Portrait & Export", editorTab == 3, testTag = "editor_tab_export") { editorTab = 3 }
            }

            // 3. Active Editor Panel
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.56f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (uiState.compareSplitX < 0.99f) {
                    ProSliderRow(
                        label = "Before / After Split Position",
                        valueText = "${(uiState.compareSplitX * 100).toInt()}%",
                        value = uiState.compareSplitX,
                        valueRange = 0.1f..0.95f,
                        testTag = "editor_compare_slider",
                        onValueChange = { editorViewModel.setCompareSplit(it) }
                    )
                }

                when (editorTab) {
                    0 -> {
                        var selectedCat by remember { mutableStateOf(LutCategory.CINEMATIC) }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(LutCategory.entries) { cat ->
                                CineChip(cat.displayName, selectedCat == cat, testTag = "editor_lut_cat_${cat.name.lowercase()}") {
                                    selectedCat = cat
                                }
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                CineChip("None / Original", uiState.selectedLut == null, testTag = "editor_lut_none") {
                                    editorViewModel.selectLut(null)
                                }
                            }
                            items(uiState.availableLuts.filter { it.category == selectedCat }, key = { it.id }) { lut ->
                                CineChip(
                                    label = lut.name,
                                    selected = uiState.selectedLut?.id == lut.id,
                                    testTag = "editor_lut_${lut.id}",
                                    onClick = { editorViewModel.selectLut(lut) }
                                )
                            }
                        }
                        ProSliderRow(
                            label = "LUT Intensity",
                            valueText = "${(uiState.lutIntensity * 100).toInt()}%",
                            value = uiState.lutIntensity,
                            valueRange = 0f..1f,
                            enabled = uiState.selectedLut != null,
                            testTag = "editor_lut_intensity",
                            onValueChange = { editorViewModel.updateLutIntensity(it) }
                        )
                    }
                    1 -> {
                        val g = uiState.grade
                        ProSliderRow("Exposure", String.format("%+.2f EV", g.exposure), g.exposure, -2f..2f, testTag = "ed_exposure") { v -> editorViewModel.updateGrade { it.copy(exposure = v) } }
                        ProSliderRow("Contrast", String.format("%.2f", g.contrast), g.contrast, 0.5f..1.6f, testTag = "ed_contrast") { v -> editorViewModel.updateGrade { it.copy(contrast = v) } }
                        ProSliderRow("Saturation", String.format("%.2f", g.saturation), g.saturation, 0f..2f, testTag = "ed_saturation") { v -> editorViewModel.updateGrade { it.copy(saturation = v) } }
                        ProSliderRow("Temperature", String.format("%+.2f", g.temperature), g.temperature, -1f..1f, testTag = "ed_temp") { v -> editorViewModel.updateGrade { it.copy(temperature = v) } }
                        ProSliderRow("Tint", String.format("%+.2f", g.tint), g.tint, -1f..1f, testTag = "ed_tint") { v -> editorViewModel.updateGrade { it.copy(tint = v) } }
                        ProSliderRow("Highlights", String.format("%+.2f", g.highlights), g.highlights, -1f..1f, testTag = "ed_highlights") { v -> editorViewModel.updateGrade { it.copy(highlights = v) } }
                        ProSliderRow("Shadows", String.format("%+.2f", g.shadows), g.shadows, -1f..1f, testTag = "ed_shadows") { v -> editorViewModel.updateGrade { it.copy(shadows = v) } }
                        ProSliderRow("Whites", String.format("%+.2f", g.whites), g.whites, -1f..1f, testTag = "ed_whites") { v -> editorViewModel.updateGrade { it.copy(whites = v) } }
                        ProSliderRow("Blacks", String.format("%+.2f", g.blacks), g.blacks, -1f..1f, testTag = "ed_blacks") { v -> editorViewModel.updateGrade { it.copy(blacks = v) } }
                        ProSliderRow("Vibrance", String.format("%+.2f", g.vibrance), g.vibrance, -1f..1f, testTag = "ed_vibrance") { v -> editorViewModel.updateGrade { it.copy(vibrance = v) } }
                        ProSliderRow("Sharpness", "${(g.sharpness * 100).toInt()}%", g.sharpness, 0f..1f, testTag = "ed_sharpness") { v -> editorViewModel.updateGrade { it.copy(sharpness = v) } }
                        ProSliderRow("Fade", "${(g.fade * 100).toInt()}%", g.fade, 0f..0.4f, testTag = "ed_fade") { v -> editorViewModel.updateGrade { it.copy(fade = v) } }
                        ProSliderRow("Vignette", "${(g.vignette * 100).toInt()}%", g.vignette, 0f..1f, testTag = "ed_vignette") { v -> editorViewModel.updateGrade { it.copy(vignette = v) } }
                    }
                    2 -> {
                        val l = uiState.lens
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Anamorphic 2.39:1 + Flare", style = MaterialTheme.typography.bodyMedium, color = CineWhite)
                            Switch(checked = l.anamorphicEnabled, onCheckedChange = { en -> editorViewModel.updateLens { it.copy(anamorphicEnabled = en) } })
                        }
                        ProSliderRow("Anamorphic Intensity", "${(l.anamorphicIntensity * 100).toInt()}%", l.anamorphicIntensity, 0f..1f, enabled = l.anamorphicEnabled, testTag = "ed_anamorphic") { v -> editorViewModel.updateLens { it.copy(anamorphicIntensity = v) } }
                        ProSliderRow("Film Grain", "${(l.filmGrain * 100).toInt()}%", l.filmGrain, 0f..1f, testTag = "ed_grain") { v -> editorViewModel.updateLens { it.copy(filmGrain = v) } }
                        ProSliderRow("Subtle Halation", "${(l.halation * 100).toInt()}%", l.halation, 0f..1f, testTag = "ed_halation") { v -> editorViewModel.updateLens { it.copy(halation = v) } }
                        ProSliderRow("Lens Vignette", "${(l.lensVignette * 100).toInt()}%", l.lensVignette, 0f..1f, testTag = "ed_lens_vig") { v -> editorViewModel.updateLens { it.copy(lensVignette = v) } }
                        ProSliderRow("Chromatic Aberration", "${(l.chromaticAberration * 100).toInt()}%", l.chromaticAberration, 0f..1f, testTag = "ed_ca") { v -> editorViewModel.updateLens { it.copy(chromaticAberration = v) } }
                    }
                    3 -> {
                        if (clip != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CineSurface)
                                    .border(1.dp, CineBorder, RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("PORTRAIT DEPTH RE-FOCUS", style = MaterialTheme.typography.labelLarge, color = CineCyan)
                                if (clip.hasPortraitMaskData) {
                                    ProSliderRow(
                                        label = "Post-Recording Portrait Bokeh",
                                        valueText = "${(uiState.portraitBlurIntensity * 100).toInt()}%",
                                        value = uiState.portraitBlurIntensity,
                                        valueRange = 0f..1f,
                                        accentColor = CineCyan,
                                        testTag = "ed_post_portrait_blur",
                                        onValueChange = { editorViewModel.updatePortraitBlur(it) }
                                    )
                                } else {
                                    Text(
                                        text = "Portrait mask/depth data was not captured for this clip. Post-recording blur adjustment is disabled to prevent fake whole-frame blurring.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = CineWarning
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CineSurface)
                                    .border(1.dp, CineBorder, RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("CLIP DIAGNOSTICS", style = MaterialTheme.typography.labelLarge, color = CineSilver)
                                Text("Resolution: ${clip.width}×${clip.height} @ ${clip.fps}fps", style = MaterialTheme.typography.bodyMedium, color = CineWhite)
                                Text("Codec & Bitrate: ${clip.codec} (${clip.bitrateMbps} Mbps)", style = MaterialTheme.typography.bodyMedium, color = CineWhite)
                                Text("Profile & Depth: ${clip.colorProfile} • ${clip.bitDepth} (${clip.colorFormat})", style = MaterialTheme.typography.bodyMedium, color = CineWhite)
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Export as H.265 / HEVC", style = MaterialTheme.typography.bodyMedium, color = if (supportsHevcExport) CineWhite else CineSlate)
                                Switch(
                                    checked = useHevcExport,
                                    enabled = supportsHevcExport && !uiState.isExporting,
                                    onCheckedChange = { useHevcExport = it }
                                )
                            }

                            Button(
                                onClick = { editorViewModel.exportVideo(useHevc = useHevcExport) },
                                enabled = !uiState.isExporting,
                                modifier = Modifier.fillMaxWidth().testTag("export_video_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineObsidian)
                            ) {
                                Icon(Icons.Default.FileDownload, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Export Graded Copy (Preserves Original)")
                            }
                        }
                    }
                }
            }
        }
    }
}
