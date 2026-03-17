package com.prox.camera.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Range
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.SeekBar
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.prox.camera.camera.CameraCapabilities
import com.prox.camera.camera.CameraController
import com.prox.camera.camera.FpsOptions
import com.prox.camera.camera.WhiteBalancePreset
import com.prox.camera.databinding.FragmentCameraBinding
import com.prox.camera.pipeline.CameraPipeline

/**
 * Camera preview fragment with functional manual controls and video recording.
 */
class CameraFragment : Fragment() {

    companion object {
        private const val TAG = "CameraFragment"
        fun newInstance() = CameraFragment()
    }

    private var _binding: FragmentCameraBinding? = null
    private val binding get() = _binding!!

    private lateinit var pipeline: CameraPipeline
    private var capabilities: CameraCapabilities? = null
    private var availableFpsOptions = listOf<Range<Int>>()
    private var availableWbPresets = listOf<WhiteBalancePreset>()

    // Shutter speed mapping for seek bar
    private var shutterSpeedValues = listOf<Long>()

    private var recordTimerHandler = Handler(Looper.getMainLooper())
    private var recordStartTime = 0L

    private val recordTimerRunnable = object : Runnable {
        override fun run() {
            if (pipeline.isRecording) {
                val elapsed = System.currentTimeMillis() - recordStartTime
                binding.tvRecordTimer.text = formatRecordTime(elapsed)
                recordTimerHandler.postDelayed(this, 1000)
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCameraBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        pipeline = CameraPipeline(requireContext())
        pipeline.setCallback(pipelineCallback)
        pipeline.initialize(binding.surfacePreview)

        setupControlListeners()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        recordTimerHandler.removeCallbacks(recordTimerRunnable)
        pipeline.release()
        _binding = null
    }

    // --- Pipeline Callback ---

    private val pipelineCallback = object : CameraPipeline.Callback {
        override fun onPipelineReady(capabilities: CameraCapabilities) {
            this@CameraFragment.capabilities = capabilities
            initializeControlRanges(capabilities)
        }

        override fun onPipelineError(message: String) {
            Log.e(TAG, "Pipeline error: $message")
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
        }

        override fun onPreviewStarted() {
            Log.d(TAG, "Preview started")
        }

        override fun onPreviewStopped() {
            Log.d(TAG, "Preview stopped")
        }

        override fun onRecordingStarted() {
            binding.btnRecord.text = "STOP"
            binding.tvRecordTimer.visibility = View.VISIBLE
            recordStartTime = System.currentTimeMillis()
            recordTimerHandler.post(recordTimerRunnable)
        }

        override fun onRecordingStopped(file: java.io.File) {
            binding.btnRecord.text = "REC"
            binding.tvRecordTimer.visibility = View.GONE
            recordTimerHandler.removeCallbacks(recordTimerRunnable)
            Toast.makeText(requireContext(), "Video saved", Toast.LENGTH_SHORT).show()
        }
    }

    // --- Control Initialization ---

    private fun initializeControlRanges(caps: CameraCapabilities) {
        val controller = pipeline.controller ?: return

        // Camera info display
        binding.tvCameraInfo.text = buildString {
            append("Camera ${caps.cameraId} | ${caps.hardwareLevelString}")
            append(" | ${caps.sensorOrientation}°")
        }

        // ISO range
        caps.isoRange?.let { range ->
            binding.seekIso.max = range.upper - range.lower
            binding.seekIso.progress = caps.isoRange.lower - range.lower  // Start at min ISO
            binding.tvIsoValue.text = range.lower.toString()
        } ?: run {
            binding.seekIso.isEnabled = false
            binding.tvIsoValue.text = "N/A"
        }

        // Shutter speed
        shutterSpeedValues = controller.getAvailableShutterSpeeds()
        if (shutterSpeedValues.isNotEmpty()) {
            binding.seekShutter.max = shutterSpeedValues.size - 1
            val mid = shutterSpeedValues.size / 2
            binding.seekShutter.progress = mid
            binding.tvShutterValue.text = controller.formatShutterSpeed(shutterSpeedValues[mid])
        } else {
            binding.seekShutter.isEnabled = false
            binding.tvShutterValue.text = "N/A"
        }

        // Stabilization
        binding.toggleStabilization.isEnabled = 
            caps.availableVideoStabilizationModes.contains(android.hardware.camera2.CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON) ||
            caps.availableOpticalStabilizationModes.contains(android.hardware.camera2.CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)

        val evRange = caps.exposureCompensationRange
        val evTotal = evRange.upper - evRange.lower
        binding.seekEv.max = evTotal
        binding.seekEv.progress = -evRange.lower  // Center at 0
        binding.tvEvValue.text = "0"

        if (caps.supportsManualFocus) {
            binding.seekFocus.max = 1000
            binding.seekFocus.progress = 0
            binding.tvFocusValue.text = "∞"
        } else {
            binding.seekFocus.isEnabled = false
            binding.tvFocusValue.text = "N/A"
        }

        setupFpsSpinner(caps)
        setupWbSpinner(caps)
        updateExposureControlState(binding.toggleAe.isChecked)
        updateFocusControlState(binding.toggleAf.isChecked)
    }

    // --- Control Listeners ---

    private fun setupControlListeners() {
        binding.toggleAe.setOnCheckedChangeListener { _, isManual ->
            pipeline.controller?.setAutoExposure(!isManual)
            updateExposureControlState(isManual)
            applySettings()
        }

        binding.seekIso.setOnSeekBarChangeListener(object : SimpleSeekBarListener() {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val range = capabilities?.isoRange ?: return
                val iso = range.lower + progress
                binding.tvIsoValue.text = iso.toString()
                pipeline.controller?.setIso(iso)
                applySettings()
            }
        })

        binding.seekShutter.setOnSeekBarChangeListener(object : SimpleSeekBarListener() {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                if (progress >= shutterSpeedValues.size) return
                val ns = shutterSpeedValues[progress]
                binding.tvShutterValue.text = pipeline.controller?.formatShutterSpeed(ns) ?: ""
                pipeline.controller?.setShutterSpeed(ns)
                applySettings()
            }
        })

        binding.seekEv.setOnSeekBarChangeListener(object : SimpleSeekBarListener() {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val evRange = capabilities?.exposureCompensationRange ?: return
                val ev = evRange.lower + progress
                val evStep = capabilities?.exposureCompensationStep ?: 1f
                binding.tvEvValue.text = String.format("%.1f", ev * evStep)
                pipeline.controller?.setExposureCompensation(ev)
                applySettings()
            }
        })

        binding.toggleAf.setOnCheckedChangeListener { _, isManual ->
            pipeline.controller?.setAutoFocus(!isManual)
            updateFocusControlState(isManual)
            applySettings()
        }

        binding.seekFocus.setOnSeekBarChangeListener(object : SimpleSeekBarListener() {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val maxDist = capabilities?.maxFocusDistance ?: return
                val distance = (progress / 1000f) * maxDist
                binding.tvFocusValue.text = if (distance < 0.01f) "∞" else String.format("%.2f", distance)
                pipeline.controller?.setFocusDistance(distance)
                applySettings()
            }
        })

        binding.btnSwitchCamera.setOnClickListener {
            pipeline.switchCamera()
        }

        binding.btnRecord.setOnClickListener {
            if (pipeline.isRecording) {
                pipeline.stopRecording()
            } else {
                val file = java.io.File(requireContext().getExternalFilesDir(null), "video_${System.currentTimeMillis()}.mp4")
                pipeline.startRecording(file)
            }
        }

        binding.toggleStabilization.setOnCheckedChangeListener { _, isChecked ->
            pipeline.controller?.setVideoStabilization(isChecked)
            applySettings()
        }

        binding.seekKelvin.max = 8000
        binding.seekKelvin.setOnSeekBarChangeListener(object : SimpleSeekBarListener() {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val kelvin = 2000 + progress
                binding.tvKelvinValue.text = "${kelvin}K"
                pipeline.controller?.setManualWhiteBalance(kelvin)
                applySettings()
            }
        })
    }

    private fun formatRecordTime(millis: Long): String {
        val sec = (millis / 1000) % 60
        val min = (millis / (1000 * 60)) % 60
        val hr = (millis / (1000 * 60 * 60))
        return String.format("%02d:%02d:%02d", hr, min, sec)
    }

    private fun setupFpsSpinner(caps: CameraCapabilities) {
        val availablePresets = FpsOptions.PRESETS.filter { preset ->
            caps.supportedFpsRanges.any { it.upper >= preset }
        }
        availableFpsOptions = availablePresets.map { fps ->
            FpsOptions.findClosestRange(fps, caps.supportedFpsRanges)
        }
        val labels = availablePresets.map { "${it} FPS" }
        val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_item, labels)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerFps.adapter = adapter
        val defaultIdx = availablePresets.indexOf(30).coerceAtLeast(0)
        binding.spinnerFps.setSelection(defaultIdx)
        binding.spinnerFps.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (pos < availableFpsOptions.size) {
                    pipeline.controller?.setTargetFpsRange(availableFpsOptions[pos])
                    applySettings()
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun setupWbSpinner(caps: CameraCapabilities) {
        availableWbPresets = WhiteBalancePreset.entries.filter { preset ->
            preset == WhiteBalancePreset.MANUAL || caps.availableAwbModes.contains(preset.awbMode)
        }
        val labels = availableWbPresets.map { it.displayName }
        val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_item, labels)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerWb.adapter = adapter
        binding.spinnerWb.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (pos < availableWbPresets.size) {
                    val preset = availableWbPresets[pos]
                    pipeline.controller?.setWhiteBalancePreset(preset)
                    binding.layoutKelvin.visibility = if (preset == WhiteBalancePreset.MANUAL) View.VISIBLE else View.GONE
                    applySettings()
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun updateExposureControlState(isManual: Boolean) {
        binding.seekIso.isEnabled = isManual
        binding.seekShutter.isEnabled = isManual
        binding.seekEv.isEnabled = !isManual
    }

    private fun updateFocusControlState(isManual: Boolean) {
        binding.seekFocus.isEnabled = isManual
    }

    private fun applySettings() {
        pipeline.applySettings()
    }

    abstract class SimpleSeekBarListener : SeekBar.OnSeekBarChangeListener {
        override fun onStartTrackingTouch(seekBar: SeekBar) {}
        override fun onStopTrackingTouch(seekBar: SeekBar) {}
    }
}
