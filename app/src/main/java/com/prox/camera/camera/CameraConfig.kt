package com.prox.camera.camera

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.util.Range
import android.util.Size

/**
 * Immutable snapshot of a camera device's capabilities.
 * Queried once at startup and cached — no repeated characteristic lookups.
 */
data class CameraCapabilities(
    val cameraId: String,
    val facing: Int,
    val hardwareLevel: Int,
    val sensorOrientation: Int,
    val supportedPreviewSizes: List<Size>,
    val supportedVideoSizes: List<Size>,
    val supportedFpsRanges: List<Range<Int>>,
    val isoRange: Range<Int>?,
    val exposureTimeRange: Range<Long>?,
    val maxFocusDistance: Float,
    val exposureCompensationRange: Range<Int>,
    val exposureCompensationStep: Float,
    val hasManualSensor: Boolean,
    val hasManualPostProcessing: Boolean,
    val availableAwbModes: IntArray,
    val availableVideoStabilizationModes: IntArray,
    val availableOpticalStabilizationModes: IntArray
) {
    val isBackFacing: Boolean get() = facing == CameraCharacteristics.LENS_FACING_BACK
    val isFrontFacing: Boolean get() = facing == CameraCharacteristics.LENS_FACING_FRONT
    val supportsManualExposure: Boolean get() = hasManualSensor && isoRange != null && exposureTimeRange != null
    val supportsManualFocus: Boolean get() = maxFocusDistance > 0f

    val hardwareLevelString: String
        get() = when (hardwareLevel) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "UNKNOWN"
        }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CameraCapabilities) return false
        return cameraId == other.cameraId
    }

    override fun hashCode(): Int = cameraId.hashCode()
}

/**
 * Mutable state container for manual camera controls.
 * Thread-confined to the camera handler thread — no synchronization needed.
 */
data class ManualControls(
    var autoExposure: Boolean = true,
    var iso: Int = 100,
    var shutterSpeedNs: Long = 16_666_666L,  // 1/60s default
    var autoFocus: Boolean = true,
    var focusDistance: Float = 0f,
    var whiteBalanceMode: Int = CaptureRequest.CONTROL_AWB_MODE_AUTO,
    var manualWhiteBalanceKelvin: Int = 5500,
    var exposureCompensation: Int = 0,
    var targetFpsRange: Range<Int> = Range(30, 30),
    var videoStabilization: Boolean = false
)

/**
 * White balance preset with display name and Camera2 AWB mode constant.
 */
enum class WhiteBalancePreset(val displayName: String, val awbMode: Int) {
    AUTO("Auto", CaptureRequest.CONTROL_AWB_MODE_AUTO),
    DAYLIGHT("Daylight", CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT),
    CLOUDY("Cloudy", CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT),
    SHADE("Shade", CaptureRequest.CONTROL_AWB_MODE_SHADE),
    TUNGSTEN("Tungsten", CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT),
    FLUORESCENT("Fluorescent", CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT),
    WARM_FLUORESCENT("Warm Fluorescent", CaptureRequest.CONTROL_AWB_MODE_WARM_FLUORESCENT),
    TWILIGHT("Twilight", CaptureRequest.CONTROL_AWB_MODE_TWILIGHT),
    MANUAL("Manual (K)", CaptureRequest.CONTROL_AWB_MODE_OFF);

    companion object {
        fun fromAwbMode(mode: Int): WhiteBalancePreset =
            entries.firstOrNull { it.awbMode == mode } ?: AUTO
    }
}

/**
 * Predefined FPS options for capture.
 */
object FpsOptions {
    val PRESETS = intArrayOf(24, 30, 60)

    fun findClosestRange(
        target: Int,
        available: List<Range<Int>>
    ): Range<Int> {
        // Prefer exact match with fixed range
        available.firstOrNull { it.lower == target && it.upper == target }?.let { return it }
        // Prefer range where upper == target
        available.firstOrNull { it.upper == target }?.let { return it }
        // Fallback: closest upper bound
        return available.minByOrNull { kotlin.math.abs(it.upper - target) }
            ?: Range(30, 30)
    }
}
