package com.prox.camera.encoder

import android.media.MediaCodec
import android.media.MediaMuxer
import android.util.Log
import java.nio.ByteBuffer

/**
 * Thread-safe wrapper for MediaMuxer.
 * Synchronizes track addition and writing sample data between Video and Audio encoders.
 */
class MediaMuxerWrapper(outputPath: String) {
    companion object {
        private const val TAG = "MediaMuxerWrapper"
    }

    private val muxer: MediaMuxer = MediaMuxer(outputPath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var isStarted = false
    private var numTracksAdded = 0
    private val expectedTracks = 2 // Video + Audio

    @Synchronized
    fun addTrack(format: android.media.MediaFormat, isVideo: Boolean): Int {
        if (isStarted) throw IllegalStateException("Muxer already started")
        
        val index = muxer.addTrack(format)
        if (isVideo) {
            videoTrackIndex = index
            Log.d(TAG, "Video track added: $index")
        } else {
            audioTrackIndex = index
            Log.d(TAG, "Audio track added: $index")
        }
        
        numTracksAdded++
        if (numTracksAdded == expectedTracks) {
            muxer.start()
            isStarted = true
            Log.d(TAG, "Muxer started")
        }
        return index
    }

    @Synchronized
    fun writeSampleData(trackIndex: Int, byteBuf: ByteBuffer, bufferInfo: MediaCodec.BufferInfo) {
        if (!isStarted) {
            // Drop frames until started
            return
        }
        try {
            muxer.writeSampleData(trackIndex, byteBuf, bufferInfo)
        } catch (e: Exception) {
            Log.e(TAG, "Error writing sample data to track $trackIndex", e)
        }
    }

    @Synchronized
    fun stop() {
        if (isStarted) {
            try {
                muxer.stop()
                Log.d(TAG, "Muxer stopped")
            } catch (e: Exception) {
                Log.e(TAG, "Error stopping muxer", e)
            }
            isStarted = false
        }
        try {
            muxer.release()
            Log.d(TAG, "Muxer released")
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing muxer", e)
        }
    }

    @Synchronized
    fun isStarted(): Boolean = isStarted
}
