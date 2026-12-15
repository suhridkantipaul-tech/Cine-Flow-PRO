package com.example.gallery

import android.content.Context
import android.opengl.GLES30
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.example.core.model.ColorGradeParams
import com.example.core.model.LensEffectsParams
import com.example.gl.CineShaderPrograms
import com.example.lut.ParsedLut3D
import com.example.portrait.MaskSidecarReader
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference

data class EditorEffectState(
    val grade: ColorGradeParams = ColorGradeParams(),
    val lens: LensEffectsParams = LensEffectsParams(),
    val lut: ParsedLut3D? = null,
    val lutIntensity: Float = 0.85f,
    val portraitBlurIntensity: Float = 0f,
    val compareSplitX: Float = 1.0f
)

@UnstableApi
class CineMedia3GlEffect(
    private val stateRef: AtomicReference<EditorEffectState>,
    private val maskSidecarPath: String?
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return CineMedia3ShaderProgram(useHdr, stateRef, maskSidecarPath)
    }
}

@UnstableApi
private class CineMedia3ShaderProgram(
    useHdr: Boolean,
    private val stateRef: AtomicReference<EditorEffectState>,
    maskSidecarPath: String?
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity = */ 2) {

    private var videoW = 1920
    private var videoH = 1080
    private var bokehProgram = 0
    private var gradeProgram = 0
    private var quadVbo = 0
    private var lutTexId = 0
    private var maskTexId = 0
    private var bokehFbo = 0
    private var bokehFboTex = 0

    private var lastLutId: String? = null
    private var activeLutSize = 0
    private val maskReader: MaskSidecarReader? = maskSidecarPath?.let { path ->
        val file = File(path)
        if (file.exists()) MaskSidecarReader(file).takeIf { it.isValid() } else null
    }
    private var maskReuseBuffer: ByteBuffer? = null

    init {
        bokehProgram = CineShaderPrograms.buildProgram(
            CineShaderPrograms.PASSTHROUGH_VERTEX,
            CineShaderPrograms.PORTRAIT_BOKEH_FRAGMENT
        )
        gradeProgram = CineShaderPrograms.buildProgram(
            CineShaderPrograms.PASSTHROUGH_VERTEX,
            CineShaderPrograms.GRADE_LUT_LENS_FRAGMENT
        )

        val quad = floatArrayOf(
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f
        )
        val bufs = IntArray(1)
        GLES30.glGenBuffers(1, bufs, 0)
        quadVbo = bufs[0]
        val bb = ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder())
        bb.asFloatBuffer().put(quad).position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, bb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        val texs = IntArray(2)
        GLES30.glGenTextures(2, texs, 0)
        lutTexId = texs[0]
        maskTexId = texs[1]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        videoW = inputWidth.coerceAtLeast(1)
        videoH = inputHeight.coerceAtLeast(1)
        ensureBokehFbo(videoW, videoH)
        return Size(videoW, videoH)
    }

    private fun ensureBokehFbo(w: Int, h: Int) {
        if (bokehFbo != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(bokehFbo), 0)
            GLES30.glDeleteTextures(1, intArrayOf(bokehFboTex), 0)
        }
        val f = IntArray(1)
        val t = IntArray(1)
        GLES30.glGenFramebuffers(1, f, 0)
        GLES30.glGenTextures(1, t, 0)
        bokehFbo = f[0]
        bokehFboTex = t[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bokehFboTex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bokehFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, bokehFboTex, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            val state = stateRef.get()
            val lut = state.lut
            if (lut != null && lut.id != lastLutId) {
                lastLutId = lut.id
                activeLutSize = lut.size
                GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
                GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
                GLES30.glTexImage3D(
                    GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA8,
                    lut.size, lut.size, lut.size, 0,
                    GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, lut.toDirectBuffer()
                )
            } else if (lut == null) {
                lastLutId = null
                activeLutSize = 0
            }

            // Preserve BaseGlShaderProgram's currently bound output FBO
            val savedFbo = IntArray(1)
            GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, savedFbo, 0)

            var gradeInputTex = inputTexId
            if (maskReader != null && state.portraitBlurIntensity > 0.02f && bokehFbo != 0) {
                val tsMs = presentationTimeUs / 1000L
                val maskBuf = maskReader.getMaskForTimestampMs(tsMs, maskReuseBuffer)
                if (maskBuf != null) {
                    maskReuseBuffer = maskBuf
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexId)
                    GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
                    GLES30.glTexImage2D(
                        GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8,
                        maskReader.width, maskReader.height, 0,
                        GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, maskBuf
                    )

                    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bokehFbo)
                    GLES30.glViewport(0, 0, videoW, videoH)
                    GLES30.glUseProgram(bokehProgram)
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, inputTexId)
                    GLES30.glUniform1i(loc(bokehProgram, "uInputTex"), 0)
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexId)
                    GLES30.glUniform1i(loc(bokehProgram, "uMaskTex"), 1)
                    GLES30.glUniform2f(loc(bokehProgram, "uTexelSize"), 1f / videoW, 1f / videoH)
                    GLES30.glUniform1i(loc(bokehProgram, "uPortraitEnabled"), 1)
                    GLES30.glUniform1f(loc(bokehProgram, "uBlurRadius"), state.portraitBlurIntensity * 22f)
                    GLES30.glUniform1f(loc(bokehProgram, "uBokehAspect"), if (state.lens.anamorphicEnabled) 1.85f else 1.0f)
                    GLES30.glUniform1f(loc(bokehProgram, "uSoftness"), 0.4f)
                    drawQuad()
                    gradeInputTex = bokehFboTex
                }
            }

            // Restore Media3 output FBO & draw final Grade + LUT + Lens pass
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, savedFbo[0])
            GLES30.glViewport(0, 0, videoW, videoH)
            GLES30.glUseProgram(gradeProgram)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, gradeInputTex)
            GLES30.glUniform1i(loc(gradeProgram, "uInputTex"), 0)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
            GLES30.glUniform1i(loc(gradeProgram, "uLutTex"), 1)

            GLES30.glUniform2f(loc(gradeProgram, "uTexelSize"), 1f / videoW, 1f / videoH)
            val useLut = if (lut != null && activeLutSize > 1) 1 else 0
            GLES30.glUniform1i(loc(gradeProgram, "uLutEnabled"), useLut)
            GLES30.glUniform1f(loc(gradeProgram, "uLutIntensity"), state.lutIntensity)
            GLES30.glUniform1f(loc(gradeProgram, "uFlatCurveMix"), 0f)

            val g = state.grade
            GLES30.glUniform1f(loc(gradeProgram, "uExposure"), g.exposure)
            GLES30.glUniform1f(loc(gradeProgram, "uContrast"), g.contrast)
            GLES30.glUniform1f(loc(gradeProgram, "uSaturation"), g.saturation)
            GLES30.glUniform1f(loc(gradeProgram, "uTemperature"), g.temperature)
            GLES30.glUniform1f(loc(gradeProgram, "uTint"), g.tint)
            GLES30.glUniform1f(loc(gradeProgram, "uHighlights"), g.highlights)
            GLES30.glUniform1f(loc(gradeProgram, "uShadows"), g.shadows)
            GLES30.glUniform1f(loc(gradeProgram, "uWhites"), g.whites)
            GLES30.glUniform1f(loc(gradeProgram, "uBlacks"), g.blacks)
            GLES30.glUniform1f(loc(gradeProgram, "uVibrance"), g.vibrance)
            GLES30.glUniform1f(loc(gradeProgram, "uSharpness"), g.sharpness)
            GLES30.glUniform1f(loc(gradeProgram, "uFade"), g.fade)
            GLES30.glUniform1f(loc(gradeProgram, "uVignette"), (g.vignette + state.lens.lensVignette).coerceIn(0f, 1.2f))

            GLES30.glUniform1i(loc(gradeProgram, "uAnamorphicEnabled"), if (state.lens.anamorphicEnabled) 1 else 0)
            GLES30.glUniform1f(loc(gradeProgram, "uAnamorphicIntensity"), state.lens.anamorphicIntensity)
            GLES30.glUniform1f(loc(gradeProgram, "uFilmGrain"), state.lens.filmGrain)
            GLES30.glUniform1f(loc(gradeProgram, "uHalation"), state.lens.halation)
            GLES30.glUniform1f(loc(gradeProgram, "uChromaticAberration"), state.lens.chromaticAberration)
            GLES30.glUniform1f(loc(gradeProgram, "uTimeSec"), (presentationTimeUs / 1_000_000f) % 100f)
            GLES30.glUniform1f(loc(gradeProgram, "uCompareSplit"), state.compareSplitX)
            GLES30.glUniform1i(loc(gradeProgram, "uBypassAll"), 0)

            drawQuad()
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e)
        }
    }

    private fun loc(program: Int, name: String): Int =
        GLES30.glGetUniformLocation(program, name)

    private fun drawQuad() {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    override fun release() {
        super.release()
        if (bokehFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(bokehFbo), 0)
        if (bokehFboTex != 0) GLES30.glDeleteTextures(1, intArrayOf(bokehFboTex), 0)
        if (lutTexId != 0 || maskTexId != 0) GLES30.glDeleteTextures(2, intArrayOf(lutTexId, maskTexId), 0)
        if (quadVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(quadVbo), 0)
        if (bokehProgram != 0) GLES30.glDeleteProgram(bokehProgram)
        if (gradeProgram != 0) GLES30.glDeleteProgram(gradeProgram)
    }
}
