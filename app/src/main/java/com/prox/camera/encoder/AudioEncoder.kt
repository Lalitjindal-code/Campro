package com.prox.camera.encoder

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaRecorder
import android.util.Log
import java.nio.ByteBuffer

/**
 * Encapsulates MediaCodec audio encoding lifecycle.
 * Captures PCM from AudioRecord and encodes to AAC.
 */
class AudioEncoder(
    private val config: AudioEncoderConfig,
    private val muxer: MediaMuxerWrapper
) {
    companion object {
        private const val TAG = "AudioEncoder"
        private const val TIMEOUT_USEC = 10000L
    }

    private var encoder: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var trackIndex = -1
    private var isRunning = false
    private var thread: Thread? = null
    private val bufferInfo = MediaCodec.BufferInfo()

    @SuppressLint("MissingPermission")
    fun prepare() {
        val format = MediaFormat.createAudioFormat(config.mimeType, config.sampleRate, config.channelCount)
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        format.setInteger(MediaFormat.KEY_BIT_RATE, config.bitrate)

        val codec = MediaCodec.createEncoderByType(config.mimeType)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder = codec

        val minBufferSize = AudioRecord.getMinBufferSize(
            config.sampleRate,
            if (config.channelCount == 1) AudioFormat.CHANNEL_IN_MONO else AudioFormat.CHANNEL_IN_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            config.sampleRate,
            if (config.channelCount == 1) AudioFormat.CHANNEL_IN_MONO else AudioFormat.CHANNEL_IN_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBufferSize * 2
        )
    }

    fun start() {
        encoder?.start()
        audioRecord?.startRecording()
        isRunning = true
        
        thread = Thread {
            runRecordingLoop()
        }.apply { start() }
    }

    private fun runRecordingLoop() {
        val codec = encoder ?: return
        val record = audioRecord ?: return
        val pcmBuffer = ByteBuffer.allocateDirect(4096)

        while (isRunning) {
            // 1. Read from Mic
            val readSize = record.read(pcmBuffer, pcmBuffer.capacity())
            if (readSize > 0) {
                // 2. Feed to Encoder
                val inputIndex = codec.dequeueInputBuffer(TIMEOUT_USEC)
                if (inputIndex >= 0) {
                    val inputBuffer = codec.getInputBuffer(inputIndex)!!
                    inputBuffer.clear()
                    pcmBuffer.position(0)
                    pcmBuffer.limit(readSize)
                    inputBuffer.put(pcmBuffer)
                    
                    val pts = System.nanoTime() / 1000 // Microseconds
                    codec.queueInputBuffer(inputIndex, 0, readSize, pts, 0)
                }
            }

            // 3. Drain Encoder
            drain(false)
        }
        
        // Final drain
        drain(true)
    }

    private fun drain(endOfStream: Boolean) {
        val codec = encoder ?: return
        while (true) {
            val outputBufferIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_USEC)
            if (outputBufferIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) break
            } else if (outputBufferIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val newFormat = codec.outputFormat
                trackIndex = muxer.addTrack(newFormat, false)
            } else if (outputBufferIndex >= 0) {
                val encodedData = codec.getOutputBuffer(outputBufferIndex)!!
                if (bufferInfo.size != 0 && muxer.isStarted()) {
                    encodedData.position(bufferInfo.offset)
                    encodedData.limit(bufferInfo.offset + bufferInfo.size)
                    muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                }
                codec.releaseOutputBuffer(outputBufferIndex, false)
                if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
    }

    fun stop() {
        isRunning = false
        thread?.join()
        thread = null
        audioRecord?.stop()
        audioRecord?.release()
        audioRecord = null
        encoder?.stop()
        encoder?.release()
        encoder = null
    }
}
