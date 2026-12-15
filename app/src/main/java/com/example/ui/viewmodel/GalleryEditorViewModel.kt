package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.example.core.model.ColorGradeParams
import com.example.core.model.LensEffectsParams
import com.example.core.model.LutInfo
import com.example.core.model.VideoClipItem
import com.example.data.repository.CineRepository
import com.example.gallery.EditorEffectState
import com.example.gallery.VideoExportEngine
import com.example.lut.CubeLutEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

data class EditorUiState(
    val clip: VideoClipItem? = null,
    val availableLuts: List<LutInfo> = CubeLutEngine.getBuiltInLuts(),
    val selectedLut: LutInfo? = null,
    val lutIntensity: Float = 0.85f,
    val grade: ColorGradeParams = ColorGradeParams(),
    val lens: LensEffectsParams = LensEffectsParams(),
    val portraitBlurIntensity: Float = 0f,
    val compareSplitX: Float = 1.0f,
    val isExporting: Boolean = false,
    val exportProgress: Int = 0,
    val statusMessage: String? = null
)

@UnstableApi
class GalleryEditorViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val repository = CineRepository(context)
    private val exportEngine = VideoExportEngine(context)

    val effectStateRef = AtomicReference(EditorEffectState())

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.allLuts.collect { luts ->
                _uiState.update { it.copy(availableLuts = luts) }
            }
        }
    }

    fun loadClip(clipId: Long) {
        viewModelScope.launch {
            val clip = repository.getClipById(clipId) ?: return@launch
            val luts = _uiState.value.availableLuts
            val activeLut = luts.firstOrNull { it.id == clip.activeLutId }
            val parsedLut = activeLut?.let { CubeLutEngine.loadLut(it) }

            val newState = EditorEffectState(
                grade = clip.colorGrade,
                lens = clip.lensEffects,
                lut = parsedLut,
                lutIntensity = clip.lutIntensity,
                portraitBlurIntensity = if (clip.hasPortraitMaskData) clip.portraitBlurIntensity else 0f,
                compareSplitX = 1.0f
            )
            effectStateRef.set(newState)
            _uiState.update {
                it.copy(
                    clip = clip,
                    selectedLut = activeLut,
                    lutIntensity = clip.lutIntensity,
                    grade = clip.colorGrade,
                    lens = clip.lensEffects,
                    portraitBlurIntensity = newState.portraitBlurIntensity,
                    compareSplitX = 1.0f
                )
            }
        }
    }

    fun selectLut(lut: LutInfo?) {
        _uiState.update { it.copy(selectedLut = lut) }
        viewModelScope.launch(Dispatchers.IO) {
            val parsed = lut?.let { CubeLutEngine.loadLut(it) }
            effectStateRef.set(effectStateRef.get().copy(lut = parsed))
        }
    }

    fun updateLutIntensity(value: Float) {
        val v = value.coerceIn(0f, 1f)
        _uiState.update { it.copy(lutIntensity = v) }
        effectStateRef.set(effectStateRef.get().copy(lutIntensity = v))
    }

    fun updateGrade(transform: (ColorGradeParams) -> ColorGradeParams) {
        val updated = transform(_uiState.value.grade)
        _uiState.update { it.copy(grade = updated) }
        effectStateRef.set(effectStateRef.get().copy(grade = updated))
    }

    fun updateLens(transform: (LensEffectsParams) -> LensEffectsParams) {
        val updated = transform(_uiState.value.lens)
        _uiState.update { it.copy(lens = updated) }
        effectStateRef.set(effectStateRef.get().copy(lens = updated))
    }

    fun updatePortraitBlur(value: Float) {
        val clip = _uiState.value.clip ?: return
        if (!clip.hasPortraitMaskData) return
        val v = value.coerceIn(0f, 1f)
        _uiState.update { it.copy(portraitBlurIntensity = v) }
        effectStateRef.set(effectStateRef.get().copy(portraitBlurIntensity = v))
    }

    fun setCompareSplit(splitX: Float) {
        val v = splitX.coerceIn(0.05f, 1.0f)
        _uiState.update { it.copy(compareSplitX = v) }
        effectStateRef.set(effectStateRef.get().copy(compareSplitX = v))
    }

    fun resetEdits() {
        val grade = ColorGradeParams()
        val lens = LensEffectsParams()
        _uiState.update {
            it.copy(
                selectedLut = null,
                lutIntensity = 0.85f,
                grade = grade,
                lens = lens,
                portraitBlurIntensity = 0f,
                compareSplitX = 1.0f
            )
        }
        effectStateRef.set(EditorEffectState())
    }

    fun saveNonDestructiveEdits() {
        val s = _uiState.value
        val clip = s.clip ?: return
        viewModelScope.launch {
            repository.updateClipEdits(
                clipId = clip.id,
                activeLutId = s.selectedLut?.id,
                lutIntensity = s.lutIntensity,
                colorGrade = s.grade,
                lensEffects = s.lens,
                portraitBlurIntensity = s.portraitBlurIntensity
            )
            _uiState.update { it.copy(statusMessage = "Non-destructive edits saved") }
        }
    }

    fun exportVideo(useHevc: Boolean) {
        val s = _uiState.value
        val clip = s.clip ?: return
        if (s.isExporting) return

        _uiState.update { it.copy(isExporting = true, exportProgress = 0, statusMessage = null) }
        exportEngine.exportEditedVideo(
            sourceUri = Uri.parse(clip.mediaStoreUri),
            sourceTitle = clip.title,
            effectState = effectStateRef.get(),
            maskSidecarPath = if (clip.hasPortraitMaskData) clip.maskSidecarPath else null,
            useHevc = useHevc,
            onProgress = { pct ->
                _uiState.update { it.copy(exportProgress = pct) }
            },
            onCompleted = { uri, exportTitle ->
                viewModelScope.launch {
                    repository.saveRecordedClip(
                        uri = uri,
                        title = exportTitle,
                        durationMs = clip.durationMs,
                        width = clip.width,
                        height = clip.height,
                        fps = clip.fps,
                        codec = if (useHevc) "H.265 / HEVC" else "H.264",
                        bitrateMbps = clip.bitrateMbps,
                        colorProfile = "Exported Grade",
                        bitDepth = clip.bitDepth,
                        colorFormat = clip.colorFormat,
                        hasPortraitMaskData = false,
                        maskSidecarPath = null,
                        activeLutId = null,
                        lutIntensity = 1f,
                        colorGrade = ColorGradeParams(),
                        lensEffects = LensEffectsParams(),
                        portraitBlurIntensity = 0f,
                        fileSizeBytes = clip.fileSizeBytes
                    )
                    _uiState.update {
                        it.copy(
                            isExporting = false,
                            exportProgress = 100,
                            statusMessage = "Exported to Movies/CINE_FLOW/Exports (Original preserved)"
                        )
                    }
                }
            },
            onError = { msg ->
                _uiState.update { it.copy(isExporting = false, statusMessage = "Export error: $msg") }
            }
        )
    }

    fun cancelExport() {
        exportEngine.cancelExport()
        _uiState.update { it.copy(isExporting = false, exportProgress = 0, statusMessage = "Export cancelled") }
    }

    fun clearStatus() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        exportEngine.cancelExport()
    }
}
