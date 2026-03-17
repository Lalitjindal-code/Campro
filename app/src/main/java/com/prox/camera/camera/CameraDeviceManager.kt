package com.prox.camera.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Log
import android.util.Range
import android.util.Size

/**
 * Enumerates camera devices and queries their capabilities.
 * All methods are safe to call from any thread — CameraManager is thread-safe.
 *
 * Named CameraDeviceManager to avoid collision with android.hardware.camera2.CameraManager.
 */
class CameraDeviceManager(context: Context) {

    companion object {
        private const val TAG = "CameraDeviceManager"
    }

    private val systemCameraManager: CameraManager =
        context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    private val capabilitiesCache = mutableMapOf<String, CameraCapabilities>()

    /**
     * Returns the system CameraManager for direct Camera2 API calls.
     */
    fun getSystemManager(): CameraManager = systemCameraManager

    /**
     * Enumerates all available cameras and caches their capabilities.
     */
    fun getAvailableCameras(): List<CameraCapabilities> {
        val cameras = mutableListOf<CameraCapabilities>()
        try {
            for (cameraId in systemCameraManager.cameraIdList) {
                val caps = getCameraCapabilities(cameraId)
                if (caps != null) {
                    cameras.add(caps)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to enumerate cameras", e)
        }
        return cameras
    }

    /**
     * Selects the best camera matching the requested facing direction.
     * Prefers FULL/LEVEL_3 hardware level over LIMITED/LEGACY.
     */
    fun selectCamera(facing: Int): CameraCapabilities? {
        val candidates = getAvailableCameras().filter { it.facing == facing }
        if (candidates.isEmpty()) return null

        // Prefer highest hardware level
        return candidates.maxByOrNull { it.hardwareLevel }
    }

    /**
     * Returns cached capabilities for a specific camera ID.
     */
    fun getCameraCapabilities(cameraId: String): CameraCapabilities? {
        capabilitiesCache[cameraId]?.let { return it }

        return try {
            val chars = systemCameraManager.getCameraCharacteristics(cameraId)
            val caps = buildCapabilities(cameraId, chars)
            capabilitiesCache[cameraId] = caps
            caps
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query camera $cameraId", e)
            null
        }
    }

    /**
     * Returns the optimal preview size for the given target aspect ratio and max dimension.
     * Prefers sizes close to the target that don't exceed maxWidth/maxHeight.
     */
    fun selectPreviewSize(
        capabilities: CameraCapabilities,
        targetWidth: Int,
        targetHeight: Int
    ): Size {
        val targetRatio = targetWidth.toFloat() / targetHeight.toFloat()
        val sizes = capabilities.supportedPreviewSizes

        // Filter sizes that fit within bounds
        val candidates = sizes.filter { it.width <= targetWidth && it.height <= targetHeight }
            .ifEmpty { sizes }

        // Prefer closest aspect ratio, then largest area
        return candidates
            .sortedWith(
                compareBy<Size> {
                    kotlin.math.abs((it.width.toFloat() / it.height.toFloat()) - targetRatio)
                }.thenByDescending { it.width * it.height }
            )
            .first()
    }

    private fun buildCapabilities(
        cameraId: String,
        chars: CameraCharacteristics
    ): CameraCapabilities {
        val facing = chars.get(CameraCharacteristics.LENS_FACING)
            ?: CameraCharacteristics.LENS_FACING_BACK

        val hardwareLevel = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
            ?: CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY

        val sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0

        val streamConfigMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)

        val previewSizes = streamConfigMap
            ?.getOutputSizes(android.graphics.SurfaceTexture::class.java)
            ?.toList()
            ?.sortedByDescending { it.width * it.height }
            ?: emptyList()

        val videoSizes = streamConfigMap
            ?.getOutputSizes(android.media.MediaRecorder::class.java)
            ?.toList()
            ?.sortedByDescending { it.width * it.height }
            ?: previewSizes

        val fpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?.toList()
            ?: listOf(Range(30, 30))

        // Manual sensor support
        val capabilities = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
        val hasManualSensor = capabilities.contains(
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
        )
        val hasManualPostProc = capabilities.contains(
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING
        )

        val isoRange = if (hasManualSensor) {
            chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        } else null

        val exposureTimeRange = if (hasManualSensor) {
            chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        } else null

        val focusDistances = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)
        val maxFocusDistance = focusDistances ?: 0f

        val evRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
            ?: Range(0, 0)
        val evStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)
        val evStepFloat = if (evStep != null) evStep.toFloat() else 1f

        val awbModes = chars.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES) ?: intArrayOf()
        val videoStabilizationModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: intArrayOf()
        val opticalStabilizationModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: intArrayOf()

        return CameraCapabilities(
            cameraId = cameraId,
            facing = facing,
            hardwareLevel = hardwareLevel,
            sensorOrientation = sensorOrientation,
            supportedPreviewSizes = previewSizes,
            supportedVideoSizes = videoSizes,
            supportedFpsRanges = fpsRanges,
            isoRange = isoRange,
            exposureTimeRange = exposureTimeRange,
            maxFocusDistance = maxFocusDistance,
            exposureCompensationRange = evRange,
            exposureCompensationStep = evStepFloat,
            hasManualSensor = hasManualSensor,
            hasManualPostProcessing = hasManualPostProc,
            availableAwbModes = awbModes,
            availableVideoStabilizationModes = videoStabilizationModes,
            availableOpticalStabilizationModes = opticalStabilizationModes
        )
    }
}
