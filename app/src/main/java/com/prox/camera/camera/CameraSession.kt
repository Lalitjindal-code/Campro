package com.prox.camera.camera

import android.annotation.SuppressLint
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface

/**
 * Manages Camera2 device and capture session lifecycle on a dedicated background thread.
 *
 * Lifecycle: initialize() → openCamera() → createSession() → [repeating request] → close()
 *
 * All Camera2 callbacks are dispatched on the internal camera handler thread.
 * Public methods can be called from any thread — operations are posted to the handler.
 */
class CameraSession {

    companion object {
        private const val TAG = "CameraSession"
        private const val THREAD_NAME = "CameraSessionThread"
    }

    interface Callback {
        fun onCameraOpened(device: CameraDevice)
        fun onSessionConfigured(session: CameraCaptureSession)
        fun onCameraError(errorCode: Int, message: String)
        fun onCameraDisconnected()
        fun onSessionClosed()
    }

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var callback: Callback? = null
    private var isOpening = false

    val device: CameraDevice? get() = cameraDevice
    val session: CameraCaptureSession? get() = captureSession
    val handler: Handler? get() = cameraHandler

    /**
     * Starts the camera background thread.
     * Must be called before any camera operations.
     */
    fun initialize() {
        if (cameraThread?.isAlive == true) return
        cameraThread = HandlerThread(THREAD_NAME).also {
            it.start()
            cameraHandler = Handler(it.looper)
        }
    }

    fun setCallback(callback: Callback) {
        this.callback = callback
    }

    /**
     * Opens the camera device asynchronously.
     * Callback.onCameraOpened() is called when the device is ready.
     */
    @SuppressLint("MissingPermission")
    fun openCamera(manager: CameraManager, cameraId: String) {
        val handler = cameraHandler ?: throw IllegalStateException("Session not initialized")
        if (isOpening) {
            Log.w(TAG, "Camera already opening, ignoring duplicate request")
            return
        }

        isOpening = true
        try {
            manager.openCamera(cameraId, deviceStateCallback, handler)
        } catch (e: Exception) {
            isOpening = false
            Log.e(TAG, "Failed to open camera $cameraId", e)
            callback?.onCameraError(-1, "Failed to open camera: ${e.message}")
        }
    }

    /**
     * Creates a capture session with the given output surfaces.
     * Requires an open camera device.
     */
    fun createSession(outputSurfaces: List<Surface>) {
        val device = cameraDevice ?: run {
            Log.e(TAG, "Cannot create session - no camera device")
            return
        }
        val handler = cameraHandler ?: return

        try {
            device.createCaptureSession(outputSurfaces, sessionStateCallback, handler)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create capture session", e)
            callback?.onCameraError(-1, "Session creation failed: ${e.message}")
        }
    }

    /**
     * Sets a repeating capture request on the current session.
     */
    fun setRepeatingRequest(request: CaptureRequest) {
        val session = captureSession ?: run {
            Log.w(TAG, "No active session for repeating request")
            return
        }

        try {
            session.setRepeatingRequest(request, null, cameraHandler)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to set repeating request", e)
        }
    }

    /**
     * Submits a single capture request (for photo capture, etc.)
     */
    fun capture(request: CaptureRequest, callback: CameraCaptureSession.CaptureCallback? = null) {
        val session = captureSession ?: return
        try {
            session.capture(request, callback, cameraHandler)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to submit capture request", e)
        }
    }

    /**
     * Creates a CaptureRequest.Builder for the given template.
     */
    fun createCaptureRequest(template: Int): CaptureRequest.Builder? {
        return try {
            cameraDevice?.createCaptureRequest(template)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create capture request builder", e)
            null
        }
    }

    /**
     * Closes the capture session and camera device, stops the background thread.
     */
    fun close() {
        try {
            captureSession?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing session", e)
        }
        captureSession = null

        try {
            cameraDevice?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing device", e)
        }
        cameraDevice = null
        isOpening = false

        cameraThread?.quitSafely()
        try {
            cameraThread?.join(2000)
        } catch (_: InterruptedException) {}
        cameraThread = null
        cameraHandler = null
    }

    // --- Camera device state callback ---

    private val deviceStateCallback = object : CameraDevice.StateCallback() {
        override fun onOpened(camera: CameraDevice) {
            isOpening = false
            cameraDevice = camera
            Log.d(TAG, "Camera device opened: ${camera.id}")
            callback?.onCameraOpened(camera)
        }

        override fun onDisconnected(camera: CameraDevice) {
            isOpening = false
            cameraDevice = null
            camera.close()
            Log.w(TAG, "Camera device disconnected")
            callback?.onCameraDisconnected()
        }

        override fun onError(camera: CameraDevice, error: Int) {
            isOpening = false
            cameraDevice = null
            camera.close()
            val msg = when (error) {
                ERROR_CAMERA_IN_USE -> "Camera in use"
                ERROR_MAX_CAMERAS_IN_USE -> "Max cameras in use"
                ERROR_CAMERA_DISABLED -> "Camera disabled"
                ERROR_CAMERA_DEVICE -> "Fatal camera device error"
                ERROR_CAMERA_SERVICE -> "Fatal camera service error"
                else -> "Unknown error $error"
            }
            Log.e(TAG, "Camera device error: $msg ($error)")
            callback?.onCameraError(error, msg)
        }
    }

    // --- Capture session state callback ---

    private val sessionStateCallback = object : CameraCaptureSession.StateCallback() {
        override fun onConfigured(session: CameraCaptureSession) {
            captureSession = session
            Log.d(TAG, "Capture session configured")
            callback?.onSessionConfigured(session)
        }

        override fun onConfigureFailed(session: CameraCaptureSession) {
            Log.e(TAG, "Capture session configuration failed")
            callback?.onCameraError(-1, "Session configuration failed")
        }

        override fun onClosed(session: CameraCaptureSession) {
            if (captureSession == session) {
                captureSession = null
            }
            callback?.onSessionClosed()
        }
    }
}
