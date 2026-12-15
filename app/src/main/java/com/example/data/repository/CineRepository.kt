package com.example.data.repository

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.core.model.ColorGradeParams
import com.example.core.model.LensEffectsParams
import com.example.core.model.LutCategory
import com.example.core.model.LutInfo
import com.example.core.model.VideoClipItem
import com.example.data.local.CineFlowDatabase
import com.example.data.local.GradePresetEntity
import com.example.data.local.ImportedLutEntity
import com.example.data.local.VideoClipEntity
import com.example.lut.CubeLutEngine
import com.example.lut.ParsedLut3D
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class GradePresetItem(
    val id: Long,
    val name: String,
    val colorGrade: ColorGradeParams,
    val lensEffects: LensEffectsParams,
    val lutId: String?,
    val lutIntensity: Float
)

class CineRepository(private val context: Context) {

    private val db = CineFlowDatabase.getInstance(context)
    private val clipDao = db.videoClipDao()
    private val lutDao = db.importedLutDao()
    private val presetDao = db.gradePresetDao()

    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val gradeAdapter = moshi.adapter(ColorGradeParams::class.java)
    private val lensAdapter = moshi.adapter(LensEffectsParams::class.java)

    val allClips: Flow<List<VideoClipItem>> = clipDao.observeAllClips().map { list ->
        list.map { it.toDomain() }
    }

    val allLuts: Flow<List<LutInfo>> = lutDao.observeImportedLuts().map { imported ->
        val custom = imported.map {
            LutInfo(
                id = it.id,
                name = it.name,
                category = runCatching { LutCategory.valueOf(it.categoryName) }.getOrDefault(LutCategory.CINEMATIC),
                size = it.cubeSize,
                isBuiltIn = false,
                filePath = it.localFilePath
            )
        }
        custom + CubeLutEngine.getBuiltInLuts()
    }

    val allPresets: Flow<List<GradePresetItem>> = presetDao.observePresets().map { list ->
        list.map {
            GradePresetItem(
                id = it.id,
                name = it.name,
                colorGrade = runCatching { gradeAdapter.fromJson(it.colorGradeJson) }.getOrNull() ?: ColorGradeParams(),
                lensEffects = runCatching { lensAdapter.fromJson(it.lensEffectsJson) }.getOrNull() ?: LensEffectsParams(),
                lutId = it.lutId,
                lutIntensity = it.lutIntensity
            )
        }
    }

    suspend fun saveRecordedClip(
        uri: Uri,
        title: String,
        durationMs: Long,
        width: Int,
        height: Int,
        fps: Int,
        codec: String,
        bitrateMbps: Int,
        colorProfile: String,
        bitDepth: String,
        colorFormat: String,
        hasPortraitMaskData: Boolean,
        maskSidecarPath: String?,
        activeLutId: String?,
        lutIntensity: Float,
        colorGrade: ColorGradeParams,
        lensEffects: LensEffectsParams,
        portraitBlurIntensity: Float,
        fileSizeBytes: Long
    ): Long = withContext(Dispatchers.IO) {
        clipDao.insertClip(
            VideoClipEntity(
                mediaStoreUri = uri.toString(),
                title = title,
                durationMs = durationMs,
                width = width,
                height = height,
                fps = fps,
                codec = codec,
                bitrateMbps = bitrateMbps,
                colorProfile = colorProfile,
                bitDepth = bitDepth,
                colorFormat = colorFormat,
                hasPortraitMaskData = hasPortraitMaskData,
                maskSidecarPath = maskSidecarPath,
                activeLutId = activeLutId,
                lutIntensity = lutIntensity,
                colorGradeJson = gradeAdapter.toJson(colorGrade),
                lensEffectsJson = lensAdapter.toJson(lensEffects),
                portraitBlurIntensity = portraitBlurIntensity,
                createdAtMs = System.currentTimeMillis(),
                fileSizeBytes = fileSizeBytes
            )
        )
    }

    suspend fun registerExternalVideo(uri: Uri): Long = withContext(Dispatchers.IO) {
        val existing = clipDao.getClipByUri(uri.toString())
        if (existing != null) return@withContext existing.id

        var title = "Imported Clip"
        var duration = 0L
        var size = 0L
        var width = 1920
        var height = 1080
        runCatching {
            val retriever = android.media.MediaMetadataRetriever()
            retriever.setDataSource(context, uri)
            duration = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            width = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1920
            height = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1080
            retriever.release()
        }
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) title = cursor.getString(nameIdx).substringBeforeLast('.')
                    if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                }
            }
        }

        clipDao.insertClip(
            VideoClipEntity(
                mediaStoreUri = uri.toString(),
                title = title,
                durationMs = duration,
                width = width,
                height = height,
                fps = 30,
                codec = "External MP4",
                bitrateMbps = 0,
                colorProfile = "Imported",
                bitDepth = "8-bit",
                colorFormat = "Standard",
                hasPortraitMaskData = false,
                maskSidecarPath = null,
                activeLutId = null,
                lutIntensity = 0.85f,
                colorGradeJson = gradeAdapter.toJson(ColorGradeParams()),
                lensEffectsJson = lensAdapter.toJson(LensEffectsParams()),
                portraitBlurIntensity = 0f,
                createdAtMs = System.currentTimeMillis(),
                fileSizeBytes = size
            )
        )
    }

    suspend fun getClipById(id: Long): VideoClipItem? = withContext(Dispatchers.IO) {
        clipDao.getClipById(id)?.toDomain()
    }

    suspend fun updateClipEdits(
        clipId: Long,
        activeLutId: String?,
        lutIntensity: Float,
        colorGrade: ColorGradeParams,
        lensEffects: LensEffectsParams,
        portraitBlurIntensity: Float
    ) = withContext(Dispatchers.IO) {
        val current = clipDao.getClipById(clipId) ?: return@withContext
        clipDao.updateClip(
            current.copy(
                activeLutId = activeLutId,
                lutIntensity = lutIntensity,
                colorGradeJson = gradeAdapter.toJson(colorGrade),
                lensEffectsJson = lensAdapter.toJson(lensEffects),
                portraitBlurIntensity = portraitBlurIntensity
            )
        )
    }

    suspend fun deleteClip(clipId: Long) = withContext(Dispatchers.IO) {
        val clip = clipDao.getClipById(clipId)
        if (clip?.maskSidecarPath != null) {
            runCatching { File(clip.maskSidecarPath).delete() }
        }
        clipDao.deleteClipById(clipId)
    }

    suspend fun importCubeLut(uri: Uri, category: LutCategory): Result<LutInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = queryDisplayName(uri) ?: "Custom_LUT.cube"
            val lutId = "custom_${UUID.randomUUID().toString().take(8)}"
            val lutDir = File(context.filesDir, "luts").apply { mkdirs() }
            val destFile = File(lutDir, "$lutId.cube")

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            } ?: error("Cannot read selected .cube file")

            val parsed: ParsedLut3D = destFile.inputStream().use {
                CubeLutEngine.parseCubeStream(lutId, fileName.substringBeforeLast('.'), category, it)
            } ?: run {
                destFile.delete()
                error("Invalid .cube 3D LUT file")
            }

            lutDao.insertLut(
                ImportedLutEntity(
                    id = lutId,
                    name = parsed.name,
                    categoryName = category.name,
                    cubeSize = parsed.size,
                    localFilePath = destFile.absolutePath,
                    importedAtMs = System.currentTimeMillis()
                )
            )
            LutInfo(
                id = lutId,
                name = parsed.name,
                category = category,
                size = parsed.size,
                isBuiltIn = false,
                filePath = destFile.absolutePath
            )
        }
    }

    suspend fun saveGradePreset(
        name: String,
        grade: ColorGradeParams,
        lens: LensEffectsParams,
        lutId: String?,
        lutIntensity: Float
    ) = withContext(Dispatchers.IO) {
        presetDao.insertPreset(
            GradePresetEntity(
                name = name.trim().ifBlank { "Custom Look" },
                colorGradeJson = gradeAdapter.toJson(grade),
                lensEffectsJson = lensAdapter.toJson(lens),
                lutId = lutId,
                lutIntensity = lutIntensity,
                createdAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun deletePreset(id: Long) = withContext(Dispatchers.IO) {
        presetDao.deletePresetById(id)
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c: Cursor ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun VideoClipEntity.toDomain(): VideoClipItem = VideoClipItem(
        id = id,
        mediaStoreUri = mediaStoreUri,
        title = title,
        durationMs = durationMs,
        width = width,
        height = height,
        fps = fps,
        codec = codec,
        bitrateMbps = bitrateMbps,
        colorProfile = colorProfile,
        bitDepth = bitDepth,
        colorFormat = colorFormat,
        hasPortraitMaskData = hasPortraitMaskData,
        maskSidecarPath = maskSidecarPath,
        activeLutId = activeLutId,
        lutIntensity = lutIntensity,
        colorGrade = runCatching { gradeAdapter.fromJson(colorGradeJson) }.getOrNull() ?: ColorGradeParams(),
        lensEffects = runCatching { lensAdapter.fromJson(lensEffectsJson) }.getOrNull() ?: LensEffectsParams(),
        portraitBlurIntensity = portraitBlurIntensity,
        createdAtMs = createdAtMs,
        fileSizeBytes = fileSizeBytes
    )
}
