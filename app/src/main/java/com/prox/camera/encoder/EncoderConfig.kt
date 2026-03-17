package com.prox.camera.encoder

import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.util.Size

/**
 * Configuration for video and audio encoding.
 */
data class VideoEncoderConfig(
    val width: Int,
    val height: Int,
    val bitrate: Int,
    val frameRate: Int,
    val iFrameInterval: Int = 1,
    val mimeType: String = MediaFormat.MIME_VIDEO_AVC,
    val profile: Int = MediaCodecInfo.CodecProfileLevel.AVCProfileHigh,
    val level: Int = MediaCodecInfo.CodecProfileLevel.AVCLevel4
) {
    companion object {
        fun createStandard(size: Size, bitrateMbps: Int = 10, fps: Int = 30): VideoEncoderConfig {
            return VideoEncoderConfig(
                width = size.width,
                height = size.height,
                bitrate = bitrateMbps * 1000 * 1000,
                frameRate = fps
            )
        }
    }
}

data class AudioEncoderConfig(
    val sampleRate: Int = 44100,
    val channelCount: Int = 1,
    val bitrate: Int = 128000,
    val mimeType: String = MediaFormat.MIME_AUDIO_AAC
)
