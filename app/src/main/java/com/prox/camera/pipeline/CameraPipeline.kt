package com.prox.camera.pipeline

import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.prox.camera.camera.CameraCapabilities
import com.prox.camera.camera.CameraController
import com.prox.camera.camera.CameraDeviceManager
import com.prox.camera.camera.CameraSession
import com.prox.camera.encoder.AudioEncoder
import com.prox.camera.encoder.AudioEncoderConfig
import com.prox.camera.encoder.MediaMuxerWrapper
import com.prox.camera.encoder.VideoEncoder
import com.prox.camera.encoder.VideoEncoderConfig
import com.prox.camera.gl.GlRenderer
import java.io.File

/**
 * Orchestrates the full camera pipeline: Camera2 -> OpenGL ES -> (Preview + MediaCodec).
 */
class CameraPipeline(private val context: Context) {

    companion object {
        private const val TAG = "CameraPipeline"
    }

    interface Callback {
        fun onPipelineReady(capabilities: CameraCapabilities)
        fun onPipelineError(message: String)
        fun onPreviewStarted()
        fun onPreviewStopped()
        fun onRecordingStarted()
        fun onRecordingStopped(file: File)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val deviceManager = CameraDeviceManager(context)
    private val cameraSession = CameraSession()
    private val glRenderer = GlRenderer()
    
    // Recording components
    private var videoEncoder: VideoEncoder? = null
    private var audioEncoder: AudioEncoder? = null
    private var muxer: MediaMuxerWrapper? = null
    private val stateMachine = RecordingStateMachine()

    private var cameraController: CameraController? = null
    private var currentCapabilities: CameraCapabilities? = null
    private var surfaceView: SurfaceView? = null
    private var currentFacing = CameraCharacteristics.LENS_FACING_BACK
    private var callback: Callback? = null
    private var previewSize: Size? = null
    private var isPreviewing = false
    private var currentRecordingFile: File? = null

    val controller: CameraController? get() = cameraController
    val capabilities: CameraCapabilities? get() = currentCapabilities
    val isPreviewActive: Boolean get() = isPreviewing
    val isRecording: Boolean get() = stateMachine.isRecording

    fun setCallback(callback: Callback?) {
        this.callback = callback
    }

    fun initialize(surface: SurfaceView, facing: Int = CameraCharacteristics.LENS_FACING_BACK) {
        this.surfaceView = surface
        this.currentFacing = facing

        cameraSession.initialize()
        cameraSession.setCallback(sessionCallback)
        
        glRenderer.initialize()

        surface.holder.addCallback(surfaceHolderCallback)

        if (surface.holder.surface?.isValid == true) {
            onSurfaceReady(surface.holder)
        }
    }

    fun switchCamera() {
        val newFacing = if (currentFacing == CameraCharacteristics.LENS_FACING_BACK) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }

        stopPreview()
        currentFacing = newFacing
        cameraController = null

        cameraSession.close()
        cameraSession.initialize()
        cameraSession.setCallback(sessionCallback)

        surfaceView?.holder?.let { holder ->
            if (holder.surface?.isValid == true) {
                onSurfaceReady(holder)
            }
        }
    }

    fun applySettings() {
        val controller = cameraController ?: return
        if (!isPreviewing) return
        controller.applyToSession(cameraSession)
    }

    /**
     * Starts video recording to the specified file.
     */
    fun startRecording(outputFile: File) {
        if (!isPreviewing || !stateMachine.isIdle) return
        if (!stateMachine.prepare()) return

        try {
            val size = previewSize ?: Size(1920, 1080)
            val fps = cameraController?.currentControls?.targetFpsRange?.upper ?: 30
            
            // 1. Setup Muxer
            val mux = MediaMuxerWrapper(outputFile.absolutePath)
            muxer = mux

            // 2. Setup Video Encoder
            val vConfig = VideoEncoderConfig.createStandard(size, bitrateMbps = 15, fps = fps)
            val vEncoder = VideoEncoder(vConfig, mux)
            val encoderInputSurface = vEncoder.prepare()
            videoEncoder = vEncoder

            // 3. Setup Audio Encoder
            val aConfig = AudioEncoderConfig()
            val aEncoder = AudioEncoder(aConfig, mux)
            aEncoder.prepare()
            audioEncoder = aEncoder

            // 4. Connect Encoder Surface to GL Renderer
            glRenderer.setEncoderSurface(encoderInputSurface, vEncoder)

            // 5. Start Encoders
            vEncoder.start()
            aEncoder.start()

            stateMachine.startRecording()
            currentRecordingFile = outputFile
            mainHandler.post { callback?.onRecordingStarted() }
            Log.d(TAG, "Recording started: ${outputFile.name}")

        } catch (e: Exception) {
            Log.e(TAG, "Failed to start recording", e)
            stopRecording()
            postError("Recording failed: ${e.message}")
        }
    }

    /**
     * Stops video recording.
     */
    fun stopRecording() {
        if (!stateMachine.isRecording && !stateMachine.state.equals(RecordingStateMachine.State.PREPARING)) return
        stateMachine.stopRecording()

        // Shutdown flow
        audioEncoder?.stop()
        videoEncoder?.drain(true) // Final drain with EOS
        videoEncoder?.release()
        
        glRenderer.setEncoderSurface(null, null)
        muxer?.stop()

        stateMachine.finalize()
        val file = currentRecordingFile ?: File("error.mp4")
        mainHandler.post { callback?.onRecordingStopped(file) }
        currentRecordingFile = null
        Log.d(TAG, "Recording stopped")
    }

    fun release() {
        if (stateMachine.isRecording) {
            stopRecording()
        }
        isPreviewing = false
        cameraController = null
        currentCapabilities = null
        cameraSession.close()
        glRenderer.release()
        surfaceView?.holder?.removeCallback(surfaceHolderCallback)
        surfaceView = null
    }

    private fun onSurfaceReady(holder: SurfaceHolder) {
        val caps = deviceManager.selectCamera(currentFacing) ?: run {
            postError("No camera found for facing $currentFacing")
            return
        }
        currentCapabilities = caps

        val surfaceWidth = surfaceView?.width ?: 1920
        val surfaceHeight = surfaceView?.height ?: 1080
        previewSize = deviceManager.selectPreviewSize(caps, surfaceWidth, surfaceHeight)

        Log.d(TAG, "Selected camera: ${caps.cameraId} (${caps.hardwareLevelString})")
        Log.d(TAG, "Preview size: $previewSize")

        // 1. Tell GL about the preview surface
        glRenderer.setPreviewSurface(holder.surface)

        // 2. Open Camera
        openCamera(caps.cameraId)
    }

    private fun openCamera(cameraId: String) {
        cameraSession.openCamera(deviceManager.getSystemManager(), cameraId)
    }

    private fun startPreviewInternal() {
        val device = cameraSession.device ?: return
        val caps = currentCapabilities ?: return

        // 1. Get the SurfaceTexture from GlRenderer that Camera2 will write to
        val st = glRenderer.getCameraSurfaceTexture() ?: return
        previewSize?.let { size ->
            st.setDefaultBufferSize(size.width, size.height)
        }
        val cameraOutputSurface = Surface(st)

        // 2. Create controller
        val controller = CameraController(caps, device)
        controller.setTargetSurfaces(listOf(cameraOutputSurface))
        cameraController = controller

        // 3. Create capture session with GL input surface
        cameraSession.createSession(listOf(cameraOutputSurface))
    }

    private fun stopPreview() {
        isPreviewing = false
    }

    private fun postError(msg: String) {
        Log.e(TAG, msg)
        mainHandler.post { callback?.onPipelineError(msg) }
    }

    private val surfaceHolderCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            onSurfaceReady(holder)
        }
        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
        override fun surfaceDestroyed(holder: SurfaceHolder) {
            isPreviewing = false
        }
    }

    private val sessionCallback = object : CameraSession.Callback {
        override fun onCameraOpened(device: CameraDevice) {
            startPreviewInternal()
        }

        override fun onSessionConfigured(session: CameraCaptureSession) {
            cameraController?.applyToSession(cameraSession)
            isPreviewing = true
            mainHandler.post {
                currentCapabilities?.let { callback?.onPipelineReady(it) }
                callback?.onPreviewStarted()
            }
        }

        override fun onCameraError(errorCode: Int, message: String) {
            postError("Camera error ($errorCode): $message")
        }

        override fun onCameraDisconnected() {
            isPreviewing = false
            mainHandler.post { callback?.onPreviewStopped() }
        }

        override fun onSessionClosed() {}
    }
}

