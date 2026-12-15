package com.example.portrait

import android.media.Image
import android.util.Log
import com.example.core.model.NormalizedRect
import com.example.core.model.PortraitConfig
import com.example.core.model.TrackedSubject
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

data class MaskFrameUpdate(
    val width: Int,
    val height: Int,
    val maskBuffer: ByteBuffer,
    val rawBytes: ByteArray
)

class PortraitSegmentationEngine(
    private val onMaskReady: (MaskFrameUpdate) -> Unit,
    private val onSubjectsUpdated: (List<TrackedSubject>) -> Unit
) {
    companion object {
        private const val TAG = "PortraitSegEngine"
        private const val MASK_OUT_W = 160
        private const val MASK_OUT_H = 120
    }

    private val segmenter = Segmentation.getClient(
        SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE)
            .enableRawSizeMask()
            .build()
    )

    private val faceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .enableTracking()
            .build()
    )

    private val isBusy = AtomicBoolean(false)
    private var previousMask = FloatArray(MASK_OUT_W * MASK_OUT_H)
    private var tempMask = FloatArray(MASK_OUT_W * MASK_OUT_H)
    private var hasPreviousFrame = false

    @Volatile
    private var portraitConfig = PortraitConfig()

    @Volatile
    private var currentFocusBlurMultiplier = 1.0f

    fun updateConfig(config: PortraitConfig) {
        portraitConfig = config
    }

    fun resetTemporalHistory() {
        hasPreviousFrame = false
        previousMask.fill(0f)
    }

    fun processCamera2Image(image: Image, sensorOrientation: Int, isFrontFacing: Boolean) {
        if (!portraitConfig.enabled) return
        if (!isBusy.compareAndSet(false, true)) return

        val width = image.width
        val height = image.height
        val nv21 = yuv420ToNv21(image)
        if (nv21 == null) {
            isBusy.set(false)
            return
        }

        val inputImage = InputImage.fromByteArray(
            nv21,
            width,
            height,
            sensorOrientation,
            InputImage.IMAGE_FORMAT_NV21
        )

        val segTask = segmenter.process(inputImage)
        val faceTask = if (portraitConfig.subjectTrackingEnabled) {
            faceDetector.process(inputImage)
        } else null

        segTask.addOnSuccessListener { mask ->
            val rawW = mask.width
            val rawH = mask.height
            val floatBuf = mask.buffer
            floatBuf.rewind()

            val totalRaw = rawW * rawH
            val rawArr = FloatArray(totalRaw)
            floatBuf.asFloatBuffer().get(rawArr)

            // Resample + apply edge refinement + temporal EMA consistency filter
            val alphaTemporal = (1.0f - portraitConfig.temporalSmoothing.coerceIn(0.1f, 0.88f))
            val edgePower = 1.0f + portraitConfig.edgeRefinement * 1.6f

            val rotatedW = MASK_OUT_W
            val rotatedH = MASK_OUT_H
            val outBytes = ByteArray(rotatedW * rotatedH)

            for (oy in 0 until rotatedH) {
                val ry = (oy.toFloat() / rotatedH * rawH).toInt().coerceIn(0, rawH - 1)
                for (ox in 0 until rotatedW) {
                    val sampleX = if (isFrontFacing) rotatedW - 1 - ox else ox
                    val rx = (sampleX.toFloat() / rotatedW * rawW).toInt().coerceIn(0, rawW - 1)
                    var conf = rawArr[ry * rawW + rx].coerceIn(0f, 1f)

                    // Smoothstep edge refinement around hair/shoulders
                    if (conf > 0.05f && conf < 0.95f) {
                        val t = ((conf - 0.15f) / 0.7f).coerceIn(0f, 1f)
                        conf = t * t * (3f - 2f * t)
                        if (edgePower > 1f) {
                            conf = Math.pow(conf.toDouble(), 1.0 / edgePower).toFloat().coerceIn(0f, 1f)
                        }
                    }

                    val idx = oy * rotatedW + ox
                    val smoothed = if (hasPreviousFrame) {
                        previousMask[idx] * (1f - alphaTemporal) + conf * alphaTemporal
                    } else {
                        conf
                    }
                    tempMask[idx] = smoothed
                }
            }

            // 3x3 spatial feathering pass to eliminate stair-stepping on hair edges
            for (oy in 0 until rotatedH) {
                for (ox in 0 until rotatedW) {
                    var sum = 0f
                    var count = 0
                    for (dy in -1..1) {
                        val ny = (oy + dy).coerceIn(0, rotatedH - 1)
                        for (dx in -1..1) {
                            val nx = (ox + dx).coerceIn(0, rotatedW - 1)
                            sum += tempMask[ny * rotatedW + nx]
                            count++
                        }
                    }
                    val finalVal = (sum / count).coerceIn(0f, 1f)
                    val idx = oy * rotatedW + ox
                    previousMask[idx] = finalVal
                    outBytes[idx] = (finalVal * 255f).toInt().coerceIn(0, 255).toByte()
                }
            }
            hasPreviousFrame = true

            val directBuf = ByteBuffer.allocateDirect(outBytes.size)
            directBuf.put(outBytes)
            directBuf.flip()

            onMaskReady(MaskFrameUpdate(rotatedW, rotatedH, directBuf, outBytes))
        }.addOnFailureListener { e ->
            Log.w(TAG, "Segmentation frame error", e)
        }.addOnCompleteListener {
            if (faceTask == null) {
                isBusy.set(false)
            } else {
                faceTask.addOnSuccessListener { faces ->
                    val uprightW = if (sensorOrientation == 90 || sensorOrientation == 270) height.toFloat() else width.toFloat()
                    val uprightH = if (sensorOrientation == 90 || sensorOrientation == 270) width.toFloat() else height.toFloat()
                    val tracked = faces.mapNotNull { face ->
                        val tid = face.trackingId ?: return@mapNotNull null
                        val box = face.boundingBox
                        val left = (box.left / uprightW).coerceIn(0f, 1f)
                        val top = (box.top / uprightH).coerceIn(0f, 1f)
                        val right = (box.right / uprightW).coerceIn(0f, 1f)
                        val bottom = (box.bottom / uprightH).coerceIn(0f, 1f)
                        val mappedLeft = if (isFrontFacing) 1f - right else left
                        val mappedRight = if (isFrontFacing) 1f - left else right
                        TrackedSubject(
                            trackingId = tid,
                            normalizedBounds = NormalizedRect(mappedLeft, top, mappedRight, bottom),
                            isLocked = tid == portraitConfig.lockedTrackingId
                        )
                    }
                    onSubjectsUpdated(tracked)
                }.addOnCompleteListener {
                    isBusy.set(false)
                }
            }
        }
    }

    private fun yuv420ToNv21(image: Image): ByteArray? {
        if (image.planes.size < 3) return null
        val width = image.width
        val height = image.height
        val ySize = width * height
        val uvSize = width * height / 4
        val nv21 = ByteArray(ySize + uvSize * 2)

        val yBuffer = image.planes[0].buffer
        val uBuffer = image.planes[1].buffer
        val vBuffer = image.planes[2].buffer

        val yRowStride = image.planes[0].rowStride
        val yPixelStride = image.planes[0].pixelStride
        var pos = 0
        for (row in 0 until height) {
            val rowStart = row * yRowStride
            if (yPixelStride == 1) {
                yBuffer.position(rowStart)
                yBuffer.get(nv21, pos, width)
                pos += width
            } else {
                for (col in 0 until width) {
                    nv21[pos++] = yBuffer.get(rowStart + col * yPixelStride)
                }
            }
        }

        val uvRowStride = image.planes[1].rowStride
        val uvPixelStride = image.planes[1].pixelStride
        val chromaHeight = height / 2
        val chromaWidth = width / 2
        for (row in 0 until chromaHeight) {
            val rowStart = row * uvRowStride
            for (col in 0 until chromaWidth) {
                val offset = rowStart + col * uvPixelStride
                nv21[pos++] = vBuffer.get(offset)
                nv21[pos++] = uBuffer.get(offset)
            }
        }
        return nv21
    }

    fun release() {
        runCatching { segmenter.close() }
        runCatching { faceDetector.close() }
    }
}
