package com.example.portrait

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer

/**
 * Stores and retrieves compact per-frame portrait segmentation masks (.cflowmask)
 * so post-recording portrait bokeh adjustment in the Gallery Editor operates on
 * genuine captured subject/background separation data.
 */
class MaskSidecarRecorder(private val outputFile: File) {
    private var out: DataOutputStream? = null
    private var frameCount = 0
    private var maskWidth = 0
    private var maskHeight = 0

    @Synchronized
    fun start(width: Int, height: Int) {
        outputFile.parentFile?.mkdirs()
        maskWidth = width
        maskHeight = height
        frameCount = 0
        out = DataOutputStream(BufferedOutputStream(FileOutputStream(outputFile), 16384)).apply {
            writeInt(MAGIC)
            writeInt(VERSION)
            writeInt(width)
            writeInt(height)
        }
    }

    @Synchronized
    fun writeFrame(timestampMs: Long, maskBytes: ByteArray) {
        val stream = out ?: return
        if (maskBytes.size != maskWidth * maskHeight) return
        runCatching {
            stream.writeLong(timestampMs)
            stream.write(maskBytes)
            frameCount++
        }
    }

    @Synchronized
    fun stop(): Boolean {
        runCatching {
            out?.flush()
            out?.close()
        }
        out = null
        return frameCount > 0 && outputFile.exists()
    }

    companion object {
        const val MAGIC = 0x43464D4B // "CFMK"
        const val VERSION = 1
    }
}

class MaskSidecarReader(file: File) {
    val width: Int
    val height: Int
    private val timestamps = LongArray(0)
    private val frames: List<Pair<Long, ByteArray>>

    init {
        val loaded = mutableListOf<Pair<Long, ByteArray>>()
        var w = 0
        var h = 0
        runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(file), 32768)).use { input ->
                val magic = input.readInt()
                val version = input.readInt()
                if (magic == MaskSidecarRecorder.MAGIC && version == MaskSidecarRecorder.VERSION) {
                    w = input.readInt()
                    h = input.readInt()
                    val frameSize = w * h
                    while (input.available() >= 8 + frameSize) {
                        val ts = input.readLong()
                        val bytes = ByteArray(frameSize)
                        input.readFully(bytes)
                        loaded.add(ts to bytes)
                    }
                }
            }
        }
        width = w
        height = h
        frames = loaded
    }

    fun isValid(): Boolean = width > 0 && height > 0 && frames.isNotEmpty()

    fun getMaskForTimestampMs(timestampMs: Long, reuseBuffer: ByteBuffer? = null): ByteBuffer? {
        if (frames.isEmpty()) return null
        // Binary search closest frame
        var lo = 0
        var hi = frames.lastIndex
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (frames[mid].first < timestampMs) lo = mid + 1 else hi = mid
        }
        val bestIdx = if (lo > 0 && kotlin.math.abs(frames[lo - 1].first - timestampMs) < kotlin.math.abs(frames[lo].first - timestampMs)) {
            lo - 1
        } else lo

        val data = frames[bestIdx].second
        val buf = if (reuseBuffer != null && reuseBuffer.capacity() >= data.size) {
            reuseBuffer.clear()
            reuseBuffer
        } else {
            ByteBuffer.allocateDirect(data.size)
        }
        buf.put(data)
        buf.flip()
        return buf
    }
}
