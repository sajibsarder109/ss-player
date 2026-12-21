package com.sajibsarder.ss_player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import androidx.media3.exoplayer.audio.SonicAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Audio delay via PCM offset. Positive delay inserts silence at stream start
 * (audio later); negative delay drops initial audio (audio earlier).
 * Only active for PCM16 output; other encodings pass through untouched.
 *
 * v1.1.1: fully inactive while [delayMs] == 0 or [enabled] is false, so
 * normal playback never touches this processor. The audio sink only
 * (re)builds its active processor chain on configure, so changing the delay
 * recreates the player (see PlayerScreen) rather than relying on a flush.
 */
class AudioDelayProcessor : BaseAudioProcessor() {
    @Volatile var delayMs: Long = 0
    @Volatile var enabled: Boolean = true
    private var sampleRate: Int = 0
    private var channelCount: Int = 0
    private var silenceLeft: Int = 0
    private var dropLeft: Int = 0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT ||
            inputAudioFormat.sampleRate <= 0 || inputAudioFormat.channelCount <= 0) {
            sampleRate = 0; channelCount = 0
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        return inputAudioFormat
    }

    override fun isActive(): Boolean = enabled && delayMs != 0L && sampleRate > 0

    override fun onFlush() {
        val bytes = audioDelayBytes(delayMs, sampleRate, channelCount)
        silenceLeft = if (delayMs > 0) bytes else 0
        dropLeft = if (delayMs < 0) bytes else 0
    }

    override fun onReset() { silenceLeft = 0; dropLeft = 0; sampleRate = 0; channelCount = 0 }

    override fun queueInput(inputBuffer: ByteBuffer) {
        var input = inputBuffer
        if (dropLeft > 0) {
            val frame = (channelCount * 2).coerceAtLeast(2)
            // Drop whole frames only, never split a PCM frame.
            val drop = minOf(dropLeft, input.remaining() / frame * frame)
            if (drop > 0) {
                input.position(input.position() + drop)
                dropLeft -= drop
            }
            if (!input.hasRemaining()) {
                val out = replaceOutputBuffer(0); out.flip(); return
            }
        }
        val silence = silenceLeft
        silenceLeft = 0
        val out = replaceOutputBuffer(silence + input.remaining())
        out.order(ByteOrder.nativeOrder())
        if (silence > 0) out.put(ByteArray(silence))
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
                // Software-first applies to VIDEO only. Preferring software
                // audio decoders too (v1.1.0) could break AAC playback.
                if (mimeType.startsWith("video/")) {
                    infos.sortedByDescending { info ->
                        val n = info.name.lowercase()
                        n.startsWith("c2.android") || n.startsWith("omx.google") || n.contains("ffmpeg")
                    }
                } else infos
            }
        }
    }

    override fun buildAudioSink(
        context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean
    ): AudioSink = DefaultAudioSink.Builder(context)
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
        // setAudioProcessors replaces the defaults, so Sonic (speed) and
        // SilenceSkipping must be listed explicitly (missing in v1.1.0).
        .setAudioProcessors(arrayOf(
            delayProcessor, SonicAudioProcessor(), SilenceSkippingAudioProcessor()))
        .build()
}
