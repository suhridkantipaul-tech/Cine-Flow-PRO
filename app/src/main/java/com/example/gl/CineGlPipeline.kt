package com.example.gl

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import com.example.core.model.BokehStyle
import com.example.core.model.ColorGradeParams
import com.example.core.model.ColorProfileMode
import com.example.core.model.LensEffectsParams
import com.example.core.model.PortraitConfig
import com.example.lut.ParsedLut3D
import com.example.portrait.MaskFrameUpdate
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

data class GlPipelineParams(
    val portrait: PortraitConfig = PortraitConfig(),
    val grade: ColorGradeParams = ColorGradeParams(),
    val lens: LensEffectsParams = LensEffectsParams(),
    val lutIntensity: Float = 0.85f,
    val lutEnabled: Boolean = false,
    val colorProfile: ColorProfileMode = ColorProfileMode.STANDARD,
    val supportsHardwareTonemap: Boolean = true,
    val applyLutToRecording: Boolean = false,
    val compareSplitX: Float = 1.0f // 1.0 = full graded, < 1.0 = split screen
)

class CineGlPipeline(
    private val onCameraTextureReady: (SurfaceTexture) -> Unit,
    private val onHistogramUpdated: (FloatArray) -> Unit
) {
    companion object {
        private const val TAG = "CineGlPipeline"
        private val QUAD_COORDS = floatArrayOf(
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f
        )
    }

    private var glThread: HandlerThread? = null
    private var glHandler: Handler? = null

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var dummySurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var previewEglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var encoderEglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var previewWidth = 1080
    private var previewHeight = 1920
    private var encoderWidth = 1920
    private var encoderHeight = 1080

    private var cameraTexId = 0
    private var maskTexId = 0
    private var lutTexId = 0
    private var lutSize = 0
    private var cameraSurfaceTexture: SurfaceTexture? = null
    private val texMatrix = FloatArray(16)
    private val identityMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }

    // FBOs for multi-pass processing (Pass 1: OES->2D, Pass 2: Portrait Bokeh->2D)
    private var fbo1 = 0
    private var fbo1Tex = 0
    private var fbo2 = 0
    private var fbo2Tex = 0
    private var fboW = 0
    private var fboH = 0

    // Histogram FBO (32x18)
    private var histFbo = 0
    private var histTex = 0
    private var histBuffer: ByteBuffer? = null
    private var frameCounter = 0

    // Programs
    private var oesProgram = 0
    private var bokehProgram = 0
    private var gradeProgram = 0
    private var quadVbo = 0

    @Volatile
    private var params = GlPipelineParams()

    @Volatile
    private var animatedBlurRadius = 0f

    private var pendingMask: MaskFrameUpdate? = null
    private var pendingLut: ParsedLut3D? = null
    private var clearLutRequested = false

    private val startTimeMs = System.currentTimeMillis()

    @Volatile
    private var isRecordingEncoderActive = false

    fun start() {
        if (glThread != null) return
        glThread = HandlerThread("CineGlRenderThread").apply { start() }
        glHandler = Handler(glThread!!.looper)
        glHandler?.post { initGl() }
    }

    fun updateParams(newParams: GlPipelineParams) {
        params = newParams
    }

    fun setLut(lut: ParsedLut3D?) {
        if (lut == null) {
            clearLutRequested = true
            pendingLut = null
        } else {
            pendingLut = lut
            clearLutRequested = false
        }
    }

    fun pushMaskFrame(update: MaskFrameUpdate) {
        pendingMask = update
    }

    fun attachPreviewSurface(surface: Surface, width: Int, height: Int) {
        glHandler?.post {
            if (previewEglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, previewEglSurface)
                previewEglSurface = EGL14.EGL_NO_SURFACE
            }
            previewWidth = width.coerceAtLeast(1)
            previewHeight = height.coerceAtLeast(1)
            val attribs = intArrayOf(EGL14.EGL_NONE)
            previewEglSurface = runCatching {
                EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, surface, attribs, 0)
            }.getOrDefault(EGL14.EGL_NO_SURFACE)
        }
    }

    fun detachPreviewSurface() {
        glHandler?.post {
            if (previewEglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(eglDisplay, dummySurface, dummySurface, eglContext)
                EGL14.eglDestroySurface(eglDisplay, previewEglSurface)
                previewEglSurface = EGL14.EGL_NO_SURFACE
            }
        }
    }

    fun attachEncoderSurface(surface: Surface, width: Int, height: Int) {
        glHandler?.post {
            detachEncoderSurfaceSync()
            encoderWidth = width
            encoderHeight = height
            val attribs = intArrayOf(EGL14.EGL_NONE)
            encoderEglSurface = runCatching {
                EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, surface, attribs, 0)
            }.getOrDefault(EGL14.EGL_NO_SURFACE)
            isRecordingEncoderActive = encoderEglSurface != EGL14.EGL_NO_SURFACE
        }
    }

    fun detachEncoderSurface() {
        glHandler?.post { detachEncoderSurfaceSync() }
    }

    private fun detachEncoderSurfaceSync() {
        isRecordingEncoderActive = false
        if (encoderEglSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(eglDisplay, dummySurface, dummySurface, eglContext)
            EGL14.eglDestroySurface(eglDisplay, encoderEglSurface)
            encoderEglSurface = EGL14.EGL_NO_SURFACE
        }
    }

    fun getCameraSurfaceTexture(): SurfaceTexture? = cameraSurfaceTexture

    private fun initGl() {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(eglDisplay, version, 0, version, 1)

        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            0x3142, 1, // EGL_RECORDABLE_ANDROID
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0)
        eglConfig = configs[0]

        val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)

        val pbufferAttribs = intArrayOf(EGL14.EGL_WIDTH, 16, EGL14.EGL_HEIGHT, 16, EGL14.EGL_NONE)
        dummySurface = EGL14.eglCreatePbufferSurface(eglDisplay, eglConfig, pbufferAttribs, 0)
        EGL14.eglMakeCurrent(eglDisplay, dummySurface, dummySurface, eglContext)

        setupQuadVbo()
        oesProgram = CineShaderPrograms.buildProgram(CineShaderPrograms.FULLSCREEN_VERTEX, CineShaderPrograms.OES_TO_2D_FRAGMENT)
        bokehProgram = CineShaderPrograms.buildProgram(CineShaderPrograms.PASSTHROUGH_VERTEX, CineShaderPrograms.PORTRAIT_BOKEH_FRAGMENT)
        gradeProgram = CineShaderPrograms.buildProgram(CineShaderPrograms.PASSTHROUGH_VERTEX, CineShaderPrograms.GRADE_LUT_LENS_FRAGMENT)

        val texIds = IntArray(3)
        GLES30.glGenTextures(3, texIds, 0)
        cameraTexId = texIds[0]
        maskTexId = texIds[1]
        lutTexId = texIds[2]

        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexId)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        // Init empty 1x1 mask texture
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        val initMask = ByteBuffer.allocateDirect(1).put(0.toByte()).apply { flip() }
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8, 1, 1, 0, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, initMask)

        // Init 3D LUT texture parameters
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)

        setupHistogramFbo()

        cameraSurfaceTexture = SurfaceTexture(cameraTexId).apply {
            setOnFrameAvailableListener({ st ->
                renderFrame(st)
            }, glHandler)
        }
        onCameraTextureReady(cameraSurfaceTexture!!)
    }

    private fun setupQuadVbo() {
        val bufs = IntArray(1)
        GLES30.glGenBuffers(1, bufs, 0)
        quadVbo = bufs[0]
        val bb = ByteBuffer.allocateDirect(QUAD_COORDS.size * 4).order(ByteOrder.nativeOrder())
        val fb: FloatBuffer = bb.asFloatBuffer().put(QUAD_COORDS).apply { position(0) }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, QUAD_COORDS.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun ensureFbos(width: Int, height: Int) {
        val targetW = width.coerceIn(320, 1920)
        val targetH = height.coerceIn(320, 1920)
        if (fboW == targetW && fboH == targetH && fbo1 != 0) return

        val oldFbos = intArrayOf(fbo1, fbo2)
        val oldTexs = intArrayOf(fbo1Tex, fbo2Tex)
        if (fbo1 != 0) GLES30.glDeleteFramebuffers(2, oldFbos, 0)
        if (fbo1Tex != 0) GLES30.glDeleteTextures(2, oldTexs, 0)

        fboW = targetW
        fboH = targetH

        val fbos = IntArray(2)
        val texs = IntArray(2)
        GLES30.glGenFramebuffers(2, fbos, 0)
        GLES30.glGenTextures(2, texs, 0)
        fbo1 = fbos[0]; fbo2 = fbos[1]
        fbo1Tex = texs[0]; fbo2Tex = texs[1]

        for (i in 0..1) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texs[i])
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, fboW, fboH, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbos[i])
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texs[i], 0)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun setupHistogramFbo() {
        val f = IntArray(1)
        val t = IntArray(1)
        GLES30.glGenFramebuffers(1, f, 0)
        GLES30.glGenTextures(1, t, 0)
        histFbo = f[0]
        histTex = t[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, histTex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, 32, 18, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, histFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, histTex, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        histBuffer = ByteBuffer.allocateDirect(32 * 18 * 4)
    }

    private fun renderFrame(st: SurfaceTexture) {
        EGL14.eglMakeCurrent(eglDisplay, dummySurface, dummySurface, eglContext)
        st.updateTexImage()
        st.getTransformMatrix(texMatrix)
        val timestampNs = st.timestamp

        // Upload any pending segmentation mask
        pendingMask?.let { mask ->
            pendingMask = null
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexId)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8,
                mask.width, mask.height, 0,
                GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, mask.maskBuffer
            )
        }

        // Upload any pending 3D LUT
        pendingLut?.let { lut ->
            pendingLut = null
            lutSize = lut.size
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLES30.glTexImage3D(
                GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA8,
                lut.size, lut.size, lut.size, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, lut.toDirectBuffer()
            )
        }
        if (clearLutRequested) {
            clearLutRequested = false
            lutSize = 0
        }

        val currentParams = params
        val targetW = if (isRecordingEncoderActive) encoderWidth else previewWidth
        val targetH = if (isRecordingEncoderActive) encoderHeight else previewHeight
        ensureFbos(targetW, targetH)

        // Smooth focus/bokeh transition
        val targetBlur = if (currentParams.portrait.enabled) {
            val styleMult = when (currentParams.portrait.bokehStyle) {
                BokehStyle.NATURAL -> 14f
                BokehStyle.SOFT -> 20f
                BokehStyle.STRONG -> 26f
                BokehStyle.ANAMORPHIC -> 20f
            }
            val apertureFactor = ((11f - currentParams.portrait.apertureFStop).coerceIn(0f, 9.6f) / 9.6f)
            (currentParams.portrait.blurIntensity * 0.7f + apertureFactor * 0.3f) * styleMult
        } else 0f
        val rackSpeed = currentParams.portrait.focusTransitionSpeed.coerceIn(0.08f, 1.0f)
        animatedBlurRadius += (targetBlur - animatedBlurRadius) * rackSpeed

        // PASS 1: OES Camera -> FBO 1
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo1)
        GLES30.glViewport(0, 0, fboW, fboH)
        GLES30.glUseProgram(oesProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(oesProgram, "uCameraTex"), 0)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(oesProgram, "uTexMatrix"), 1, false, texMatrix, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(oesProgram, "uDistortion"), currentParams.lens.distortionCorrection)
        drawQuad()

        // PASS 2: Portrait Bokeh (FBO 1 + Mask -> FBO 2)
        val sourceForGradeTex: Int
        if (currentParams.portrait.enabled && animatedBlurRadius > 0.2f) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo2)
            GLES30.glViewport(0, 0, fboW, fboH)
            GLES30.glUseProgram(bokehProgram)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fbo1Tex)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(bokehProgram, "uInputTex"), 0)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexId)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(bokehProgram, "uMaskTex"), 1)

            GLES30.glUniform2f(GLES30.glGetUniformLocation(bokehProgram, "uTexelSize"), 1f / fboW, 1f / fboH)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(bokehProgram, "uPortraitEnabled"), 1)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(bokehProgram, "uBlurRadius"), animatedBlurRadius)
            val aspect = if (currentParams.portrait.bokehStyle == BokehStyle.ANAMORPHIC || currentParams.lens.anamorphicEnabled) 1.85f else 1.0f
            GLES30.glUniform1f(GLES30.glGetUniformLocation(bokehProgram, "uBokehAspect"), aspect)
            val softness = if (currentParams.portrait.bokehStyle == BokehStyle.SOFT) 1.0f else 0.25f
            GLES30.glUniform1f(GLES30.glGetUniformLocation(bokehProgram, "uSoftness"), softness)
            drawQuad()
            sourceForGradeTex = fbo2Tex
        } else {
            sourceForGradeTex = fbo1Tex
        }

        // PASS 3A: Render to Preview Window Surface (always shows LUT + Grading + Lens preview!)
        if (previewEglSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(eglDisplay, previewEglSurface, previewEglSurface, eglContext)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, previewWidth, previewHeight)
            drawGradePass(sourceForGradeTex, currentParams, bypassLutAndGrade = false, allowCompareSplit = true)
            EGL14.eglSwapBuffers(eglDisplay, previewEglSurface)
        }

        // PASS 3B: Render to MediaCodec Recording Surface
        if (isRecordingEncoderActive && encoderEglSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(eglDisplay, encoderEglSurface, encoderEglSurface, eglContext)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, encoderWidth, encoderHeight)
            val preserveFlatOnly = currentParams.colorProfile == ColorProfileMode.FLAT_LOG && !currentParams.applyLutToRecording
            drawGradePass(
                inputTex = sourceForGradeTex,
                p = currentParams,
                bypassLutAndGrade = preserveFlatOnly,
                allowCompareSplit = false
            )
            EGLExt.eglPresentationTimeANDROID(eglDisplay, encoderEglSurface, timestampNs)
            EGL14.eglSwapBuffers(eglDisplay, encoderEglSurface)
        }

        // Periodic live histogram update (~every 10 frames)
        frameCounter++
        if (frameCounter % 10 == 0 && histFbo != 0) {
            EGL14.eglMakeCurrent(eglDisplay, dummySurface, dummySurface, eglContext)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, histFbo)
            GLES30.glViewport(0, 0, 32, 18)
            drawGradePass(sourceForGradeTex, currentParams, bypassLutAndGrade = false, allowCompareSplit = false)
            val buf = histBuffer
            if (buf != null) {
                buf.clear()
                GLES30.glReadPixels(0, 0, 32, 18, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
                val bins = FloatArray(24)
                val totalPixels = 32 * 18
                for (i in 0 until totalPixels) {
                    val r = buf.get(i * 4).toInt() and 0xFF
                    val g = buf.get(i * 4 + 1).toInt() and 0xFF
                    val b = buf.get(i * 4 + 2).toInt() and 0xFF
                    val luma = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
                    val bin = (luma * 23.99f).toInt().coerceIn(0, 23)
                    bins[bin] += 1f
                }
                val maxBin = bins.maxOrNull()?.coerceAtLeast(1f) ?: 1f
                for (i in bins.indices) bins[i] /= maxBin
                onHistogramUpdated(bins)
            }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        }
    }

    private fun drawGradePass(
        inputTex: Int,
        p: GlPipelineParams,
        bypassLutAndGrade: Boolean,
        allowCompareSplit: Boolean
    ) {
        GLES30.glUseProgram(gradeProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, inputTex)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(gradeProgram, "uInputTex"), 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(gradeProgram, "uLutTex"), 1)

        GLES30.glUniform2f(GLES30.glGetUniformLocation(gradeProgram, "uTexelSize"), 1f / fboW.coerceAtLeast(1), 1f / fboH.coerceAtLeast(1))
        val useLut = if (!bypassLutAndGrade && p.lutEnabled && lutSize > 1) 1 else 0
        GLES30.glUniform1i(GLES30.glGetUniformLocation(gradeProgram, "uLutEnabled"), useLut)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uLutIntensity"), p.lutIntensity)

        val flatAssist = if (p.colorProfile == ColorProfileMode.FLAT_LOG && !p.supportsHardwareTonemap) 0.85f else 0f
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uFlatCurveMix"), flatAssist)

        val g = p.grade
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uExposure"), g.exposure)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uContrast"), g.contrast)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uSaturation"), g.saturation)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uTemperature"), g.temperature)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uTint"), g.tint)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uHighlights"), g.highlights)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uShadows"), g.shadows)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uWhites"), g.whites)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uBlacks"), g.blacks)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uVibrance"), g.vibrance)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uSharpness"), g.sharpness)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uFade"), g.fade)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uVignette"), (g.vignette + p.lens.lensVignette).coerceIn(0f, 1.2f))

        GLES30.glUniform1i(GLES30.glGetUniformLocation(gradeProgram, "uAnamorphicEnabled"), if (p.lens.anamorphicEnabled) 1 else 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uAnamorphicIntensity"), p.lens.anamorphicIntensity)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uFilmGrain"), p.lens.filmGrain)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uHalation"), p.lens.halation)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uChromaticAberration"), p.lens.chromaticAberration)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uTimeSec"), ((System.currentTimeMillis() - startTimeMs) % 100_000L) / 1000f)

        GLES30.glUniform1f(GLES30.glGetUniformLocation(gradeProgram, "uCompareSplit"), if (allowCompareSplit) p.compareSplitX else 1.0f)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(gradeProgram, "uBypassAll"), if (bypassLutAndGrade && flatAssist <= 0.01f) 1 else 0)

        drawQuad()
    }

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

    fun release() {
        glHandler?.post {
            detachEncoderSurfaceSync()
            if (previewEglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, previewEglSurface)
                previewEglSurface = EGL14.EGL_NO_SURFACE
            }
            if (dummySurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, dummySurface)
                dummySurface = EGL14.EGL_NO_SURFACE
            }
            runCatching { cameraSurfaceTexture?.release() }
            cameraSurfaceTexture = null
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
            }
            eglDisplay = EGL14.EGL_NO_DISPLAY
            eglContext = EGL14.EGL_NO_CONTEXT
            glThread?.quitSafely()
            glThread = null
            glHandler = null
        }
    }
}
