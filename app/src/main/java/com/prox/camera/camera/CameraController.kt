package com.prox.camera.camera

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.RggbChannelVector
import android.util.Log
import android.util.Range
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Builds CaptureRequest with manual control parameters.
 * Encapsulates all Camera2 request builder complexity behind clean setters.
 *
 * Usage:
 *   controller.setIso(400)
 *   controller.setAutoExposure(false)
 *   controller.applyToSession(cameraSession)
 */
class CameraController(
    private val capabilities: CameraCapabilities,
    private val cameraDevice: CameraDevice
) {

    companion object {
        private const val TAG = "CameraController"
        private const val MIN_KELVIN = 2000
        private const val MAX_KELVIN = 10000
    }

    private val controls = ManualControls()
    private var surfaces = mutableListOf<android.view.Surface>()

    /**
     * Current control state (read-only snapshot).
     */
    val currentControls: ManualControls get() = controls.copy()

    /**
     * Sets output surfaces that the capture request will target.
     */
    fun setTargetSurfaces(surfaceList: List<android.view.Surface>) {
        surfaces.clear()
        surfaces.addAll(surfaceList)
    }

    // --- Exposure Controls ---

    fun setAutoExposure(enabled: Boolean) {
        controls.autoExposure = enabled
    }

    fun setIso(iso: Int) {
        val range = capabilities.isoRange ?: return
        controls.iso = iso.coerceIn(range.lower, range.upper)
        controls.autoExposure = false
    }

    /**
     * Set shutter speed in nanoseconds.
     * Common values: 1/4000s=250000, 1/1000s=1000000, 1/60s=16666666, 1/30s=33333333
     */
    fun setShutterSpeed(nanoseconds: Long) {
        val range = capabilities.exposureTimeRange ?: return
        controls.shutterSpeedNs = nanoseconds.coerceIn(range.lower, range.upper)
        controls.autoExposure = false
    }

    fun setExposureCompensation(value: Int) {
        val range = capabilities.exposureCompensationRange
        controls.exposureCompensation = value.coerceIn(range.lower, range.upper)
    }

    // --- Focus Controls ---

    fun setAutoFocus(enabled: Boolean) {
        controls.autoFocus = enabled
    }

    /**
     * Set manual focus distance in diopters (0 = infinity, max = closest).
     */
    fun setFocusDistance(distance: Float) {
        controls.focusDistance = distance.coerceIn(0f, capabilities.maxFocusDistance)
        controls.autoFocus = false
    }

    // --- White Balance Controls ---

    fun setWhiteBalanceMode(mode: Int) {
        controls.whiteBalanceMode = mode
    }

    fun setWhiteBalancePreset(preset: WhiteBalancePreset) {
        controls.whiteBalanceMode = preset.awbMode
    }

    /**
     * Set manual white balance in Kelvin (2000K-10000K).
     * Automatically sets WB mode to OFF.
     */
    fun setManualWhiteBalance(kelvin: Int) {
        controls.manualWhiteBalanceKelvin = kelvin.coerceIn(MIN_KELVIN, MAX_KELVIN)
        controls.whiteBalanceMode = CaptureRequest.CONTROL_AWB_MODE_OFF
    }

    // --- FPS Control ---

    fun setTargetFps(fps: Int) {
        controls.targetFpsRange = FpsOptions.findClosestRange(
            fps, capabilities.supportedFpsRanges
        )
    }

    fun setTargetFpsRange(range: Range<Int>) {
        controls.targetFpsRange = range
    }

    // --- Stabilization ---

    fun setVideoStabilization(enabled: Boolean) {
        controls.videoStabilization = enabled
    }

    // --- Request Building & Application ---

    /**
     * Builds a CaptureRequest from current control state.
     * Uses TEMPLATE_RECORD for video recording stability.
     */
    fun buildCaptureRequest(): CaptureRequest? {
        val builder = try {
            cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create capture request", e)
            return null
        }

        // Add all target surfaces
        for (surface in surfaces) {
            builder.addTarget(surface)
        }

        // FPS range
        builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, controls.targetFpsRange)

        // Exposure
        applyExposureSettings(builder)

        // Focus
        applyFocusSettings(builder)

        // White balance
        applyWhiteBalanceSettings(builder)

        // Noise reduction: fast mode for real-time
        builder.set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_FAST)

        // Edge enhancement: fast mode
        builder.set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_FAST)

        // Video Stabilization
        if (controls.videoStabilization) {
            if (capabilities.availableVideoStabilizationModes.contains(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)) {
                builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)
            }
            if (capabilities.availableOpticalStabilizationModes.contains(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)) {
                builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)
            }
        } else {
            builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
        }

        return builder.build()
    }

    /**
     * Builds and applies capture request to the given session.
     */
    fun applyToSession(session: CameraSession) {
        val request = buildCaptureRequest() ?: return
        session.setRepeatingRequest(request)
    }

    // --- Private helpers ---

    private fun applyExposureSettings(builder: CaptureRequest.Builder) {
        if (controls.autoExposure) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            builder.set(
                CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,
                controls.exposureCompensation
            )
        } else {
            if (!capabilities.supportsManualExposure) {
                // Fallback: use AE with compensation
                Log.w(TAG, "Manual exposure not supported, using AE with compensation")
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                builder.set(
                    CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,
                    controls.exposureCompensation
                )
                return
            }

            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, controls.iso)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, controls.shutterSpeedNs)
        }
    }

    private fun applyFocusSettings(builder: CaptureRequest.Builder) {
        if (controls.autoFocus) {
            builder.set(
                CaptureRequest.CONTROL_AF_MODE,
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
            )
        } else {
            if (!capabilities.supportsManualFocus) {
                Log.w(TAG, "Manual focus not supported, using continuous AF")
                builder.set(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                )
                return
            }

            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, controls.focusDistance)
        }
    }

    private fun applyWhiteBalanceSettings(builder: CaptureRequest.Builder) {
        if (controls.whiteBalanceMode == CaptureRequest.CONTROL_AWB_MODE_OFF) {
            if (!capabilities.hasManualPostProcessing) {
                Log.w(TAG, "Manual WB not supported, using auto")
                builder.set(
                    CaptureRequest.CONTROL_AWB_MODE,
                    CaptureRequest.CONTROL_AWB_MODE_AUTO
                )
                return
            }

            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
            val gains = kelvinToRggb(controls.manualWhiteBalanceKelvin)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            builder.set(CaptureRequest.COLOR_CORRECTION_GAINS, gains)
            // Set identity transform — gains do the work
            builder.set(
                CaptureRequest.COLOR_CORRECTION_TRANSFORM,
                ColorSpaceTransform(intArrayOf(
                    1, 1, 0, 1, 0, 1,
                    0, 1, 1, 1, 0, 1,
                    0, 1, 0, 1, 1, 1
                ))
            )
        } else {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, controls.whiteBalanceMode)
        }
    }

    /**
     * Converts color temperature in Kelvin to Camera2 RGGB channel gains.
     * Based on Tanner Helland's algorithm adapted for Camera2 gain model.
     *
     * Camera2 gains are multiplicative: G is reference (1.0), R and B are adjusted.
     */
    private fun kelvinToRggb(kelvin: Int): RggbChannelVector {
        val temp = kelvin / 100.0

        val red: Double
        val green: Double
        val blue: Double

        // Red channel
        if (temp <= 66) {
            red = 255.0
        } else {
            red = (329.698727446 * (temp - 60).pow(-0.1332047592)).coerceIn(0.0, 255.0)
        }

        // Green channel
        if (temp <= 66) {
            green = (99.4708025861 * ln(temp) - 161.1195681661).coerceIn(0.0, 255.0)
        } else {
            green = (288.1221695283 * (temp - 60).pow(-0.0755148492)).coerceIn(0.0, 255.0)
        }

        // Blue channel
        if (temp >= 66) {
            blue = 255.0
        } else if (temp <= 19) {
            blue = 0.0
        } else {
            blue = (138.5177312231 * ln(temp - 10) - 305.0447927307).coerceIn(0.0, 255.0)
        }

        // Normalize to gains relative to green
        val rGain = if (green > 0) (red / green).toFloat() else 1.0f
        val bGain = if (green > 0) (blue / green).toFloat() else 1.0f

        return RggbChannelVector(
            rGain.coerceIn(0.5f, 4.0f),
            1.0f,
            1.0f,
            bGain.coerceIn(0.5f, 4.0f)
        )
    }

    // --- Helper functions for UI value formatting ---

    /**
     * Formats shutter speed in human-readable form: "1/60s", "1/1000s", "0.5s"
     */
    fun formatShutterSpeed(nanoseconds: Long): String {
        val seconds = nanoseconds / 1_000_000_000.0
        return if (seconds < 0.5) {
            "1/${(1.0 / seconds).roundToInt()}s"
        } else {
            "${String.format("%.1f", seconds)}s"
        }
    }

    /**
     * Returns a list of common shutter speed values (in nanoseconds)
     * available within the device's exposure time range.
     */
    fun getAvailableShutterSpeeds(): List<Long> {
        val range = capabilities.exposureTimeRange ?: return emptyList()
        val commonSpeeds = longArrayOf(
            250_000L,        // 1/4000
            500_000L,        // 1/2000
            1_000_000L,      // 1/1000
            2_000_000L,      // 1/500
            4_000_000L,      // 1/250
            8_000_000L,      // 1/125
            16_666_666L,     // 1/60
            33_333_333L,     // 1/30
            66_666_666L,     // 1/15
            125_000_000L,    // 1/8
            250_000_000L,    // 1/4
            500_000_000L,    // 1/2
            1_000_000_000L   // 1s
        )
        return commonSpeeds.filter { it in range.lower..range.upper }
    }
}
