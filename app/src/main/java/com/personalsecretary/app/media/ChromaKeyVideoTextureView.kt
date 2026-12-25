package com.personalsecretary.app.media

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.AttributeSet
import android.view.Surface
import android.view.TextureView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Hardware-accelerated OpenGL ES 2.0 TextureView that decodes ExoPlayer video frames via
 * GL_TEXTURE_EXTERNAL_OES and performs real-time YCbCr green-screen chroma keying + despill
 * with premultiplied alpha transparency directly inside Jetpack Compose UI.
 */
class ChromaKeyVideoTextureView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : TextureView(context, attrs), TextureView.SurfaceTextureListener {

    private val configRef = AtomicReference(ChromaKeyConfig())
    private val frameAvailable = AtomicBoolean(false)

    @Volatile
    private var videoWidth: Int = 9
    @Volatile
    private var videoHeight: Int = 16
    @Volatile
    private var viewWidth: Int = 1
    @Volatile
    private var viewHeight: Int = 1

    private var onVideoSurfaceReady: ((Surface?) -> Unit)? = null

    private var glThread: HandlerThread? = null
    private var glHandler: Handler? = null

    // GL state — accessed exclusively on glThread
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var programId: Int = 0
    private var oesTextureId: Int = 0
    private var videoSurfaceTexture: SurfaceTexture? = null
    private var videoSurface: Surface? = null
    private var hasRenderedFrame: Boolean = false

    private val stMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private val quadVertices: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD_COORDS.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD_COORDS)
            position(0)
        }

    // Shader uniform/attribute locations
    private var aPositionLoc = -1
    private var aTexCoordLoc = -1
    private var uSTMatrixLoc = -1
    private var uFitParamsLoc = -1
    private var uKeyColorLoc = -1
    private var uChromaParamsLoc = -1
    private var uEnabledLoc = -1

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    fun setChromaKeyConfig(config: ChromaKeyConfig) {
        val clean = config.sanitized
        if (configRef.getAndSet(clean) != clean) {
            glHandler?.post { renderCurrentFrame() }
        }
    }

    fun setVideoDimensions(width: Int, height: Int) {
        if (width > 0 && height > 0 && (width != videoWidth || height != videoHeight)) {
            videoWidth = width
            videoHeight = height
            glHandler?.post { renderCurrentFrame() }
        }
    }

    fun setOnVideoSurfaceListener(listener: ((Surface?) -> Unit)?) {
        onVideoSurfaceReady = listener
        val existing = videoSurface
        if (existing != null && existing.isValid) {
            listener?.invoke(existing)
        }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
        startGlThread(surface)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
        glHandler?.post {
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                GLES20.glViewport(0, 0, viewWidth, viewHeight)
                renderCurrentFrame()
            }
        }
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        stopGlThread()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    private fun startGlThread(outputTexture: SurfaceTexture) {
        stopGlThread()
        val thread = HandlerThread("CompanionChromaGL").apply { start() }
        val handler = Handler(thread.looper)
        glThread = thread
        glHandler = handler
        handler.post { initGl(outputTexture) }
    }

    private fun stopGlThread() {
        val handler = glHandler
        val thread = glThread
        glHandler = null
        glThread = null
        if (handler != null && thread != null) {
            val done = java.util.concurrent.CountDownLatch(1)
            handler.post {
                releaseGl()
                done.countDown()
            }
            runCatching { done.await(600, java.util.concurrent.TimeUnit.MILLISECONDS) }
            thread.quitSafely()
        }
    }

    private fun initGl(outputTexture: SurfaceTexture) {
        runCatching {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) return

            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return

            val attribList = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] <= 0) {
                return
            }
            val config = configs[0] ?: return

            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) return

            val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, config, outputTexture, surfaceAttribs, 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) return

            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return

            programId = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            if (programId == 0) return

            aPositionLoc = GLES20.glGetAttribLocation(programId, "aPosition")
            aTexCoordLoc = GLES20.glGetAttribLocation(programId, "aTexCoord")
            uSTMatrixLoc = GLES20.glGetUniformLocation(programId, "uSTMatrix")
            uFitParamsLoc = GLES20.glGetUniformLocation(programId, "uFitParams")
            uKeyColorLoc = GLES20.glGetUniformLocation(programId, "uKeyColor")
            uChromaParamsLoc = GLES20.glGetUniformLocation(programId, "uChromaParams")
            uEnabledLoc = GLES20.glGetUniformLocation(programId, "uEnabled")

            val textures = IntArray(1)
            GLES20.glGenTextures(1, textures, 0)
            oesTextureId = textures[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            // Clear to fully transparent before first video frame arrives
            GLES20.glViewport(0, 0, viewWidth, viewHeight)
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            EGL14.eglSwapBuffers(eglDisplay, eglSurface)

            val st = SurfaceTexture(oesTextureId).apply {
                setOnFrameAvailableListener {
                    frameAvailable.set(true)
                    glHandler?.post { onFrameAvailableOnGlThread() }
                }
            }
            videoSurfaceTexture = st
            val surf = Surface(st)
            videoSurface = surf

            post { onVideoSurfaceReady?.invoke(surf) }
        }
    }

    private fun onFrameAvailableOnGlThread() {
        val st = videoSurfaceTexture ?: return
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE) return
        if (frameAvailable.getAndSet(false)) {
            runCatching {
                st.updateTexImage()
                st.getTransformMatrix(stMatrix)
                hasRenderedFrame = true
            }
        }
        renderCurrentFrame()
    }

    private fun renderCurrentFrame() {
        if (!hasRenderedFrame) return
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE || programId == 0) return

        GLES20.glViewport(0, 0, viewWidth, viewHeight)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        GLES20.glUseProgram(programId)

        // Compute bottom-centered aspect-fit mapping so portrait companions stand flush on the bottom bar
        val viewAspect = viewWidth.toFloat() / viewHeight.toFloat().coerceAtLeast(1f)
        val vidAspect = videoWidth.toFloat() / videoHeight.toFloat().coerceAtLeast(1f)
        val scaleX: Float
        val scaleY: Float
        val offsetX: Float
        val offsetY: Float
        if (vidAspect > viewAspect) {
            // Video wider than view: fit width, anchor bottom (y=0 in GL tex coords is bottom)
            scaleX = 1f
            scaleY = vidAspect / viewAspect
            offsetX = 0f
            offsetY = 0f
        } else {
            // Video taller or matching view: fit height, center horizontally
            scaleX = viewAspect / vidAspect
            scaleY = 1f
            offsetX = (1f - scaleX) * 0.5f
            offsetY = 0f
        }

        val cfg = configRef.get()
        GLES20.glUniformMatrix4fv(uSTMatrixLoc, 1, false, stMatrix, 0)
        GLES20.glUniform4f(uFitParamsLoc, scaleX, scaleY, offsetX, offsetY)
        GLES20.glUniform3f(uKeyColorLoc, cfg.keyR, cfg.keyG, cfg.keyB)
        GLES20.glUniform3f(uChromaParamsLoc, cfg.sensitivity, cfg.smoothness, cfg.despill)
        GLES20.glUniform1f(uEnabledLoc, if (cfg.enabled) 1f else 0f)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)

        quadVertices.position(0)
        GLES20.glEnableVertexAttribArray(aPositionLoc)
        GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 16, quadVertices)

        quadVertices.position(2)
        GLES20.glEnableVertexAttribArray(aTexCoordLoc)
        GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 16, quadVertices)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(aPositionLoc)
        GLES20.glDisableVertexAttribArray(aTexCoordLoc)

        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    private fun releaseGl() {
        val surf = videoSurface
        videoSurface = null
        post { onVideoSurfaceReady?.invoke(null) }
        runCatching { surf?.release() }
        runCatching { videoSurfaceTexture?.setOnFrameAvailableListener(null) }
        runCatching { videoSurfaceTexture?.release() }
        videoSurfaceTexture = null
        hasRenderedFrame = false

        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            runCatching {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            }
            if (programId != 0) {
                GLES20.glDeleteProgram(programId)
                programId = 0
            }
            if (oesTextureId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(oesTextureId), 0)
                oesTextureId = 0
            }
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                eglSurface = EGL14.EGL_NO_SURFACE
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        if (vs == 0) return 0
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        if (fs == 0) {
            GLES20.glDeleteShader(vs)
            return 0
        }
        val prog = GLES20.glCreateProgram()
        if (prog == 0) return 0
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        val status = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        if (status[0] == 0) {
            GLES20.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        if (shader == 0) return 0
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    companion object {
        // Interleaved (x, y, u, v) for full-screen triangle strip; v=0 is bottom, v=1 is top
        private val QUAD_COORDS = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
        )

        private const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            attribute vec2 aTexCoord;
            uniform mat4 uSTMatrix;
            uniform vec4 uFitParams;
            varying vec2 vRawCoord;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = vec4(aPosition, 0.0, 1.0);
                vec2 fitted = vec2(
                    aTexCoord.x * uFitParams.x + uFitParams.z,
                    aTexCoord.y * uFitParams.y + uFitParams.w
                );
                vRawCoord = fitted;
                vTexCoord = (uSTMatrix * vec4(fitted, 0.0, 1.0)).xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES sTexture;
            uniform vec3 uKeyColor;
            uniform vec3 uChromaParams; // x=sensitivity, y=smoothness, z=despill
            uniform float uEnabled;
            varying vec2 vRawCoord;
            varying vec2 vTexCoord;

            vec2 rgbToCbCr(vec3 c) {
                float cb = -0.168736 * c.r - 0.331264 * c.g + 0.500000 * c.b;
                float cr =  0.500000 * c.r - 0.418688 * c.g - 0.081312 * c.b;
                return vec2(cb, cr);
            }

            void main() {
                if (vRawCoord.x < 0.0 || vRawCoord.x > 1.0 || vRawCoord.y < 0.0 || vRawCoord.y > 1.0) {
                    gl_FragColor = vec4(0.0);
                    return;
                }
                vec3 rgb = texture2D(sTexture, vTexCoord).rgb;
                if (uEnabled < 0.5) {
                    gl_FragColor = vec4(rgb, 1.0);
                    return;
                }

                float sensitivity = uChromaParams.x;
                float smoothness = uChromaParams.y;
                float despill = uChromaParams.z;

                float chromaDist = distance(rgbToCbCr(rgb), rgbToCbCr(uKeyColor));
                float alphaChroma = smoothstep(sensitivity, sensitivity + smoothness, chromaDist);

                float greenExcess = rgb.g - max(rgb.r, rgb.b);
                float alphaGreenProtect = 1.0 - smoothstep(0.03, 0.14, greenExcess);
                float alpha = clamp(max(alphaChroma, alphaGreenProtect), 0.0, 1.0);

                if (despill > 0.0 && greenExcess > 0.0) {
                    float rbAvg = 0.5 * (rgb.r + rgb.b);
                    float edgeWeight = 1.0 - smoothstep(sensitivity, sensitivity + smoothness * 2.5, chromaDist) * 0.55;
                    float mixAmt = clamp(despill * edgeWeight * (greenExcess * 3.2), 0.0, 1.0);
                    float targetG = min(rgb.g, rbAvg + 0.04);
                    rgb.g = mix(rgb.g, targetG, mixAmt);
                }

                // Premultiplied RGBA output required by Android TextureView / HWUI
                gl_FragColor = vec4(rgb * alpha, alpha);
            }
        """
    }
}
