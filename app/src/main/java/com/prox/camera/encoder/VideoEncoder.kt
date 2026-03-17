package com.prox.camera.encoder

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface

/**
 * Encapsulates MediaCodec video encoding lifecycle.
 * Uses Surface input mode for zero-copy encoding from OpenGL.
 */
class VideoEncoder(
    private val config: VideoEncoderConfig,
    private val muxer: MediaMuxerWrapper
) {
    companion object {
        private const val TAG = "VideoEncoder"
        private const val TIMEOUT_USEC = 10000L
    }

    private var encoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var trackIndex = -1
    private var isRunning = false
    private val bufferInfo = MediaCodec.BufferInfo()

    /**
     * Prepares the encoder. Returns the input Surface that OpenGL should render to.
     */
    fun prepare(): Surface {
        val format = MediaFormat.createVideoFormat(config.mimeType, config.width, config.height)
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        format.setInteger(MediaFormat.KEY_BIT_RATE, config.bitrate)
        format.setInteger(MediaFormat.KEY_FRAME_RATE, config.frameRate)
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, config.iFrameInterval)
        
        // Manual profile/level
        format.setInteger(MediaFormat.KEY_PROFILE, config.profile)
        format.setInteger(MediaFormat.KEY_LEVEL, config.level)

        val codec = MediaCodec.createEncoderByType(config.mimeType)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = codec.createInputSurface()
        encoder = codec
        return inputSurface!!
    }

    fun start() {
        encoder?.start()
        isRunning = true
    }

    /**
     * Drains the encoder output buffers and writes to muxer.
     * Should be called periodically or in a loop.
     */
    fun drain(endOfStream: Boolean) {
        val codec = encoder ?: return
        if (endOfStream) {
            codec.signalEndOfStream()
        }

        while (true) {
            val outputBufferIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_USEC)
            if (outputBufferIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) break
            } else if (outputBufferIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (trackIndex != -1) throw RuntimeException("Format changed twice")
                val newFormat = codec.outputFormat
                trackIndex = muxer.addTrack(newFormat, true)
            } else if (outputBufferIndex >= 0) {
                val encodedData = codec.getOutputBuffer(outputBufferIndex) ?: throw RuntimeException("Buffer was null")
                
                if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                    bufferInfo.size = 0
                }

                if (bufferInfo.size != 0) {
                    encodedData.position(bufferInfo.offset)
                    encodedData.limit(bufferInfo.offset + bufferInfo.size)
                    muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                }

                codec.releaseOutputBuffer(outputBufferIndex, false)

                if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                    break
                }
            }
        }
    }

    fun release() {
        isRunning = false
        encoder?.stop()
        encoder?.release()
        encoder = null
        inputSurface?.release()
        inputSurface = null
    }
}
