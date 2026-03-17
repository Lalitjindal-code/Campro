package com.prox.camera.gl

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import com.prox.camera.encoder.VideoEncoder

/**
 * Main render thread for the camera pipeline.
 *
 * Orchestrates:
 * 1. OES texture creation for Camera2
 * 2. Rendering the OES texture to the Preview Surface (SurfaceView)
 * 3. Rendering the OES texture to the Encoder Surface (MediaCodec)
 */
class GlRenderer : SurfaceTexture.OnFrameAvailableListener {
    companion object {
        private const val TAG = "GlRenderer"
        private const val THREAD_NAME = "GlRendererThread"
    }

    private var renderThread: HandlerThread? = null
    private var renderHandler: Handler? = null

    private var eglCore: EglCore? = null
    private var previewSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var encoderSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var textureId: Int = GlUtil.NO_TEXTURE
    private var surfaceTexture: SurfaceTexture? = null
    private var textureProgram: TextureProgram? = null
    private var fullFrameRect: FullFrameRect? = null

    private val texMatrix = FloatArray(16)
    private var videoEncoder: VideoEncoder? = null

    /**
     * Starts the render thread and initializes EGL.
     */
    fun initialize(sharedContext: android.opengl.EGLContext? = null) {
        renderThread = HandlerThread(THREAD_NAME).also {
            it.start()
            renderHandler = Handler(it.looper)
        }

        renderHandler?.post {
            eglCore = EglCore(sharedContext, EglCore.FLAG_RECORDABLE)
            textureProgram = TextureProgram()
            fullFrameRect = FullFrameRect(textureProgram!!)
            textureId = GlUtil.createTexture(android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
            surfaceTexture = SurfaceTexture(textureId).apply {
                setOnFrameAvailableListener(this@GlRenderer)
            }
        }
    }

    /**
     * Sets the preview surface (from SurfaceView).
     */
    fun setPreviewSurface(surface: Surface) {
        renderHandler?.post {
            if (previewSurface !== EGL14.EGL_NO_SURFACE) {
                eglCore?.destroySurface(previewSurface)
            }
            previewSurface = eglCore?.createWindowSurface(surface) ?: EGL14.EGL_NO_SURFACE
            Log.d(TAG, "Preview surface set")
        }
    }

    /**
     * Sets the encoder surface (from MediaCodec).
     */
    fun setEncoderSurface(surface: Surface?, encoder: VideoEncoder?) {
        renderHandler?.post {
            if (encoderSurface !== EGL14.EGL_NO_SURFACE) {
                eglCore?.destroySurface(encoderSurface)
                encoderSurface = EGL14.EGL_NO_SURFACE
            }
            if (surface != null) {
                encoderSurface = eglCore?.createWindowSurface(surface) ?: EGL14.EGL_NO_SURFACE
                videoEncoder = encoder
                Log.d(TAG, "Encoder surface set")
            } else {
                videoEncoder = null
            }
        }
    }

    /**
     * Returns the SurfaceTexture that Camera2 should use for its output.
     */
    fun getCameraSurfaceTexture(): SurfaceTexture? = surfaceTexture

    /**
     * Releases all resources.
     */
    fun release() {
        renderHandler?.post {
            surfaceTexture?.release()
            surfaceTexture = null
            textureProgram?.release()
            textureProgram = null
            if (previewSurface !== EGL14.EGL_NO_SURFACE) {
                eglCore?.destroySurface(previewSurface)
                previewSurface = EGL14.EGL_NO_SURFACE
            }
            if (encoderSurface !== EGL14.EGL_NO_SURFACE) {
                eglCore?.destroySurface(encoderSurface)
                encoderSurface = EGL14.EGL_NO_SURFACE
            }
            eglCore?.release()
            eglCore = null
        }
        renderThread?.quitSafely()
    }

    // --- OnFrameAvailableListener ---

    override fun onFrameAvailable(st: SurfaceTexture?) {
        renderHandler?.post {
            drawFrame()
        }
    }

    private fun drawFrame() {
        val core = eglCore ?: return
        val st = surfaceTexture ?: return

        // 1. Update texture from Camera2
        st.updateTexImage()
        st.getTransformMatrix(texMatrix)

        // 2. Render to Preview
        if (previewSurface !== EGL14.EGL_NO_SURFACE) {
            core.makeCurrent(previewSurface)
            // No need to clear if full-screen quad covers everything, but good practice
            android.opengl.GLES20.glClear(android.opengl.GLES20.GL_COLOR_BUFFER_BIT)
            fullFrameRect?.draw(textureId, texMatrix)
            core.swapBuffers(previewSurface)
        }

        // 3. Render to Encoder
        if (encoderSurface !== EGL14.EGL_NO_SURFACE) {
            core.makeCurrent(encoderSurface)
            // Important: sync timestamp from SurfaceTexture to MediaCodec input surface
            core.setPresentationTime(encoderSurface, st.timestamp)
            android.opengl.GLES20.glClear(android.opengl.GLES20.GL_COLOR_BUFFER_BIT)
            fullFrameRect?.draw(textureId, texMatrix)
            core.swapBuffers(encoderSurface)
        }
    }
}
