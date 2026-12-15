package com.example.recording

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import com.example.audio.AudioCaptureEngine
import com.example.core.model.RecordingConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RecordedVideoResult(
    val uri: Uri,
    val title: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val fps: Int,
    val codec: String,
    val bitrateMbps: Int,
    val fileSizeBytes: Long
)

class VideoRecordingEngine(private val context: Context) {
    companion object {
        private const val TAG = "VideoRecordingEngine"
        private const val AUDIO_MIME = MediaFormat.MIMETYPE_AUDIO_AAC
        private const val AUDIO_BITRATE = 192_000
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var videoCodec: MediaCodec? = null
    private var audioCodec: MediaCodec? = null
    private var encoderInputSurface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var pfd: ParcelFileDescriptor? = null
    private var outputUri: Uri? = null
    private var outputTitle: String = ""

    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    @Volatile private var muxerStarted = false
    @Volatile private var isRecording = false

    private var drainJob: Job? = null
    private var startTimeNs = 0L
    private var activeConfig = RecordingConfig()
    private val muxerLock = Any()

    fun startRecording(
        config: RecordingConfig,
        audioEngine: AudioCaptureEngine,
        onError: (String) -> Unit
    ): Surface? {
        if (isRecording) return null
        activeConfig = config

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        outputTitle = "CINEFLOW_$timestamp"
        val fileName = "$outputTitle.mp4"

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CINE_FLOW")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        if (uri == null) {
            onError("Unable to create MediaStore output file")
            return null
        }
        outputUri = uri

        val descriptor = runCatching { context.contentResolver.openFileDescriptor(uri, "rw") }.getOrNull()
        if (descriptor == null) {
            onError("Unable to open output file descriptor")
            return null
        }
        pfd = descriptor

        return runCatching {
            val width = config.resolution.width
            val height = config.resolution.height
            val mime = config.codec.mimeType

            val vFormat = MediaFormat.createVideoFormat(mime, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, config.bitrateMbps * 1_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, config.fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            val vCodec = MediaCodec.createEncoderByType(mime)
            vCodec.configure(vFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = vCodec.createInputSurface()
            vCodec.start()
            videoCodec = vCodec
            encoderInputSurface = surface

            val aFormat = MediaFormat.createAudioFormat(AUDIO_MIME, AudioCaptureEngine.SAMPLE_RATE, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            val aCodec = MediaCodec.createEncoderByType(AUDIO_MIME)
            aCodec.configure(aFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            aCodec.start()
            audioCodec = aCodec

            muxer = MediaMuxer(descriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            videoTrackIndex = -1
            audioTrackIndex = -1
            muxerStarted = false
            isRecording = true
            startTimeNs = System.nanoTime()

            audioEngine.attachPcmSink { pcmBytes, size, ptsNs ->
                feedAudioPcm(pcmBytes, size, ptsNs)
            }

            drainJob = scope.launch {
                drainEncodersLoop()
            }

            surface
        }.getOrElse { err ->
            Log.e(TAG, "Failed to start recording", err)
            cleanupFailed()
            onError("Encoder init failed (${config.codec.label} ${config.resolution.label}): ${err.message}")
            null
        }
    }

    private fun feedAudioPcm(bytes: ByteArray, length: Int, ptsNs: Long) {
        val codec = audioCodec ?: return
        if (!isRecording) return
        runCatching {
            val inIdx = codec.dequeueInputBuffer(5_000)
            if (inIdx >= 0) {
                val buf = codec.getInputBuffer(inIdx) ?: return
                buf.clear()
                val copyLen = length.coerceAtMost(buf.remaining())
                buf.put(bytes, 0, copyLen)
                val ptsUs = ((ptsNs - startTimeNs).coerceAtLeast(0L)) / 1000L
                codec.queueInputBuffer(inIdx, 0, copyLen, ptsUs, 0)
            }
        }
    }

    private fun drainEncodersLoop() {
        val vInfo = MediaCodec.BufferInfo()
        val aInfo = MediaCodec.BufferInfo()
        val startTimeUs = startTimeNs / 1000L

        while (isRecording) {
            // Drain video
            videoCodec?.let { vc ->
                val outIdx = vc.dequeueOutputBuffer(vInfo, 5_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        synchronized(muxerLock) {
                            if (!muxerStarted) {
                                videoTrackIndex = muxer?.addTrack(vc.outputFormat) ?: -1
                                maybeStartMuxer()
                            }
                        }
                    }
                    outIdx >= 0 -> {
                        val buf = vc.getOutputBuffer(outIdx)
                        if (buf != null && (vInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && vInfo.size > 0) {
                            vInfo.presentationTimeUs = (vInfo.presentationTimeUs - startTimeUs).coerceAtLeast(0L)
                            synchronized(muxerLock) {
                                if (muxerStarted && videoTrackIndex >= 0) {
                                    buf.position(vInfo.offset)
                                    buf.limit(vInfo.offset + vInfo.size)
                                    muxer?.writeSampleData(videoTrackIndex, buf, vInfo)
                                }
                            }
                        }
                        vc.releaseOutputBuffer(outIdx, false)
                    }
                }
            }

            // Drain audio
            audioCodec?.let { ac ->
                val outIdx = ac.dequeueOutputBuffer(aInfo, 2_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        synchronized(muxerLock) {
                            if (!muxerStarted) {
                                audioTrackIndex = muxer?.addTrack(ac.outputFormat) ?: -1
                                maybeStartMuxer()
                            }
                        }
                    }
                    outIdx >= 0 -> {
                        val buf = ac.getOutputBuffer(outIdx)
                        if (buf != null && (aInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && aInfo.size > 0) {
                            synchronized(muxerLock) {
                                if (muxerStarted && audioTrackIndex >= 0) {
                                    buf.position(aInfo.offset)
                                    buf.limit(aInfo.offset + aInfo.size)
                                    muxer?.writeSampleData(audioTrackIndex, buf, aInfo)
                                }
                            }
                        }
                        ac.releaseOutputBuffer(outIdx, false)
                    }
                }
            }
        }
    }

    private fun maybeStartMuxer() {
        if (!muxerStarted && videoTrackIndex >= 0 && audioTrackIndex >= 0) {
            muxer?.start()
            muxerStarted = true
        }
    }

    fun stopRecording(audioEngine: AudioCaptureEngine): RecordedVideoResult? {
        if (!isRecording) return null
        isRecording = false
        audioEngine.attachPcmSink(null)

        val durationMs = ((System.nanoTime() - startTimeNs) / 1_000_000L).coerceAtLeast(100L)
        runCatching { drainJob?.cancel() }
        drainJob = null

        runCatching {
            videoCodec?.signalEndOfInputStream()
            videoCodec?.stop()
            videoCodec?.release()
        }
        videoCodec = null

        runCatching {
            audioCodec?.stop()
            audioCodec?.release()
        }
        audioCodec = null

        runCatching { encoderInputSurface?.release() }
        encoderInputSurface = null

        synchronized(muxerLock) {
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
            muxer = null
            muxerStarted = false
        }

        runCatching { pfd?.close() }
        pfd = null

        val uri = outputUri ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val doneValues = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            runCatching { context.contentResolver.update(uri, doneValues, null, null) }
        }

        val sizeBytes = runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
        }.getOrDefault(0L)

        return RecordedVideoResult(
            uri = uri,
            title = outputTitle,
            durationMs = durationMs,
            width = activeConfig.resolution.width,
            height = activeConfig.resolution.height,
            fps = activeConfig.fps,
            codec = activeConfig.codec.label,
            bitrateMbps = activeConfig.bitrateMbps,
            fileSizeBytes = sizeBytes
        )
    }

    private fun cleanupFailed() {
        isRecording = false
        runCatching { videoCodec?.release() }
        runCatching { audioCodec?.release() }
        runCatching { encoderInputSurface?.release() }
        runCatching { muxer?.release() }
        runCatching { pfd?.close() }
        videoCodec = null
        audioCodec = null
        encoderInputSurface = null
        muxer = null
        pfd = null
        outputUri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
        outputUri = null
    }
}
