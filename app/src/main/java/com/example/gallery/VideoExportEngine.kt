package com.example.gallery

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

@UnstableApi
class VideoExportEngine(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var transformer: Transformer? = null
    private var isExporting = false

    fun exportEditedVideo(
        sourceUri: Uri,
        sourceTitle: String,
        effectState: EditorEffectState,
        maskSidecarPath: String?,
        useHevc: Boolean,
        onProgress: (Int) -> Unit,
        onCompleted: (Uri, String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (isExporting) return
        isExporting = true

        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val exportTitle = "${sourceTitle}_GRADED_$timestamp"
        val tempOutFile = File(exportDir, "$exportTitle.mp4")
        if (tempOutFile.exists()) tempOutFile.delete()

        val stateRef = AtomicReference(effectState.copy(compareSplitX = 1.0f))
        val glEffect = CineMedia3GlEffect(stateRef, maskSidecarPath)
        val editedMediaItem = EditedMediaItem.Builder(MediaItem.fromUri(sourceUri))
            .setEffects(Effects(emptyList(), listOf(glEffect)))
            .build()

        val progressHolder = ProgressHolder()
        val progressRunnable = object : Runnable {
            override fun run() {
                val t = transformer ?: return
                val state = t.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress(progressHolder.progress.coerceIn(0, 99))
                }
                if (isExporting) {
                    mainHandler.postDelayed(this, 250)
                }
            }
        }

        val listener = object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                isExporting = false
                mainHandler.removeCallbacks(progressRunnable)
                val publishedUri = publishToMediaStore(tempOutFile, "$exportTitle.mp4")
                tempOutFile.delete()
                if (publishedUri != null) {
                    onProgress(100)
                    onCompleted(publishedUri, exportTitle)
                } else {
                    onError("Failed to save exported video to Movies/CINE_FLOW")
                }
            }

            override fun onError(
                composition: Composition,
                exportResult: ExportResult,
                exportException: ExportException
            ) {
                isExporting = false
                mainHandler.removeCallbacks(progressRunnable)
                tempOutFile.delete()
                onError(exportException.message ?: "Export failed")
            }
        }

        val builder = Transformer.Builder(context).addListener(listener)
        if (useHevc) {
            builder.setVideoMimeType(androidx.media3.common.MimeTypes.VIDEO_H265)
        } else {
            builder.setVideoMimeType(androidx.media3.common.MimeTypes.VIDEO_H264)
        }

        val t = builder.build()
        transformer = t
        t.start(editedMediaItem, tempOutFile.absolutePath)
        mainHandler.post(progressRunnable)
    }

    fun cancelExport() {
        isExporting = false
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { transformer?.cancel() }
        transformer = null
    }

    private fun publishToMediaStore(file: File, fileName: String): Uri? {
        if (!file.exists()) return null
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CINE_FLOW/Exports")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                FileInputStream(file).use { input ->
                    input.copyTo(out)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                context.contentResolver.update(uri, done, null, null)
            }
            uri
        }.getOrNull()
    }
}
