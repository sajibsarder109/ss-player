package com.sajibsarder.ss_player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Audio delay via PCM offset. Positive delay inserts silence at stream start
 * (audio later); negative delay drops initial audio (audio earlier).
 * Only active for PCM16 output; other encodings pass through untouched.
 * Changing [delayMs] takes effect on next sink flush (seek / new item).
 */
class AudioDelayProcessor : BaseAudioProcessor() {
    @Volatile var delayMs: Long = 0
    private var bytesPerMs: Int = 0
    private var silenceLeft: Int = 0
    private var dropLeft: Int = 0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            bytesPerMs = 0
            return AudioProcessor.AudioFormat.NOT_SET
        }
        bytesPerMs = inputAudioFormat.sampleRate * inputAudioFormat.channelCount * 2 / 1000
        return inputAudioFormat
    }

    // Stay active even at 0 so a later delay change applies on next flush.
    override fun isActive(): Boolean = bytesPerMs > 0

    override fun onFlush() {
        val bytes = (kotlin.math.abs(delayMs) * bytesPerMs).toInt()
        // Keep frame alignment (even byte count for PCM16 stereo/mono is fine).
        silenceLeft = if (delayMs > 0) bytes else 0
        dropLeft = if (delayMs < 0) bytes else 0
    }

    override fun onReset() { silenceLeft = 0; dropLeft = 0; bytesPerMs = 0 }

    override fun queueInput(inputBuffer: ByteBuffer) {
        var input = inputBuffer
        if (dropLeft > 0) {
            val drop = minOf(dropLeft, input.remaining())
            input.position(input.position() + drop)
            dropLeft -= drop
            if (!input.hasRemaining()) return
        }
        val silence = silenceLeft
        silenceLeft = 0
        val out = replaceOutputBuffer(silence + input.remaining())
        out.order(ByteOrder.nativeOrder())
        repeat(silence) { out.put(0) }
        out.put(input)
        out.flip()
    }
}

class SSRenderersFactory(
    context: Context,
    private val delayProcessor: AudioDelayProcessor,
    preferSoftwareVideo: Boolean
) : DefaultRenderersFactory(context) {
    init {
        if (preferSoftwareVideo) {
            setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                val infos = androidx.media3.exoplayer.mediacodec.MediaCodecUtil
                    .getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
                // Software decoders first (c2.android.* / OMX.google.*), HW as fallback.
                infos.sortedByDescending { info ->
                    val n = info.name.lowercase()
                    n.startsWith("c2.android") || n.startsWith("omx.google") || n.contains("ffmpeg")
                }
            }
        }
    }

    override fun buildAudioSink(
        context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean
    ): AudioSink = DefaultAudioSink.Builder(context)
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
        .setAudioProcessors(arrayOf(delayProcessor))
        .build()
}
