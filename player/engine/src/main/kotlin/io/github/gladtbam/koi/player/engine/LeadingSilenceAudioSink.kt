package io.github.gladtbam.koi.player.engine

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.extractor.Ac3Util
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 开始播放、跳转后先送 [silenceMillis] 静音，见 [io.github.gladtbam.koi.core.model.LeadingSilence]。
 *
 * 静音排在第一段声音前面，时间接得上。这段时间里报告的位置停在第一段声音的开头，画面停在第一帧等着，
 * 位置不会往回退，也不会报出片头之前的负数。
 *
 * 直通时静音也要是同一种格式的，功放才不用重新识别：杜比数字和杜比数字+ 用准备好的一帧静音（[silentFrame]），
 * DTS、TrueHD 没有，照旧直接播放。杜比数字+ 的一帧也可以更短，和静音的一帧长短不同时也直接播放：音频输出按收到的第一帧算时间。
 */
@OptIn(UnstableApi::class)
internal class LeadingSilenceAudioSink(
    sink: AudioSink,
    private val silenceMillis: Int,
    private val silentFrame: (SilentFrame) -> ByteArray,
) : ForwardingAudioSink(sink) {

    private var format: Format? = null

    /** 从头播放或跳转以后还没有声音。中途换格式是接着播的，不插静音。 */
    private var atStart = true

    /** 还没送完的静音，和它的时间。 */
    private var silence: Silence? = null

    /** 插了静音时第一段真正的声音的时间。 */
    private var startsAtUs = C.TIME_UNSET

    override fun configure(config: AudioSink.AudioSinkConfig) {
        format = config.format
        super.configure(config)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (atStart) {
            atStart = false
            silence = format?.let { silenceBefore(it, buffer, presentationTimeUs) }
            if (silence != null) startsAtUs = presentationTimeUs
        }
        val left = silence
        if (left != null) {
            // 音频输出没收下时，下次还是同一段声音来，接着送剩下的
            if (!send(left)) return false
            silence = null
        }
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val position = super.getCurrentPositionUs(sourceEnded)
        if (position == AudioSink.CURRENT_POSITION_NOT_SET || startsAtUs == C.TIME_UNSET) return position
        return maxOf(position, startsAtUs)
    }

    override fun flush() {
        startOver()
        super.flush()
    }

    override fun reset() {
        startOver()
        super.reset()
    }

    private fun startOver() {
        atStart = true
        silence = null
        startsAtUs = C.TIME_UNSET
    }

    private fun send(silence: Silence): Boolean {
        while (silence.pieces > 0) {
            // 上一次没收下的还没读完，不能从头来
            if (!silence.sending) {
                silence.buffer.rewind()
                silence.sending = true
            }
            if (!super.handleBuffer(silence.buffer, silence.timeUs, 1)) return false
            silence.sending = false
            silence.timeUs += silence.pieceUs
            silence.pieces--
        }
        return true
    }

    private fun silenceBefore(format: Format, first: ByteBuffer, timeUs: Long): Silence? {
        if (silenceMillis <= 0 || format.sampleRate <= 0) return null
        val piece = if (format.sampleMimeType == MimeTypes.AUDIO_RAW) pcm(format) else encoded(format, first)
        if (piece == null) return null
        val (bytes, frames) = piece
        val pieceUs = frames * C.MICROS_PER_SECOND / format.sampleRate
        // 不够一帧的算一帧
        val pieces = ((silenceMillis * 1_000L + pieceUs - 1) / pieceUs).toInt()
        // 音频输出只收小端的，ByteBuffer 默认是大端
        val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.LITTLE_ENDIAN).put(bytes)
        return Silence(buffer, pieceUs, pieces, timeUs - pieces * pieceUs)
    }

    /** 一小段 PCM 静音和它有几个采样；8 位的 PCM 静音不是 0，也基本见不到，不管。 */
    private fun pcm(format: Format): Pair<ByteArray, Int>? {
        if (format.pcmEncoding == C.ENCODING_PCM_8BIT || format.pcmEncoding == Format.NO_VALUE) return null
        val frames = format.sampleRate / PCM_PIECES_PER_SECOND
        return ByteArray(frames * Util.getPcmFrameSize(format.pcmEncoding, format.channelCount)) to frames
    }

    private fun encoded(format: Format, first: ByteBuffer): Pair<ByteArray, Int>? {
        val frame = SilentFrame.entries.firstOrNull {
            it.fits(format.sampleMimeType, format.sampleRate, surround = format.channelCount > 2)
        } ?: return null
        if (first.remaining() < SYNC_HEADER_BYTES ||
            Ac3Util.parseAc3SyncframeAudioSampleCount(first) != SilentFrame.SAMPLES
        ) {
            return null
        }
        return silentFrame(frame) to SilentFrame.SAMPLES
    }

    private class Silence(val buffer: ByteBuffer, val pieceUs: Long, var pieces: Int, var timeUs: Long) {
        var sending = false
    }

    private companion object {
        /** PCM 每次送 1/50 秒，各种采样率都是整数个采样。 */
        const val PCM_PIECES_PER_SECOND = 50

        /** 一帧的开头读到这么多字节，就知道有多少个采样。 */
        const val SYNC_HEADER_BYTES = 6
    }
}

/** 直通时用的一帧静音，各是 48 kHz、1536 个采样，由 FFmpeg 编码。 */
internal enum class SilentFrame(val resource: Int, private val enhanced: Boolean, private val surround: Boolean) {
    AC3_STEREO(R.raw.silence_ac3_stereo, enhanced = false, surround = false),
    AC3_SURROUND(R.raw.silence_ac3_surround, enhanced = false, surround = true),
    E_AC3_STEREO(R.raw.silence_eac3_stereo, enhanced = true, surround = false),
    E_AC3_SURROUND(R.raw.silence_eac3_surround, enhanced = true, surround = true),
    ;

    fun fits(mimeType: String?, sampleRate: Int, surround: Boolean): Boolean {
        val enhanced = when (mimeType) {
            MimeTypes.AUDIO_AC3 -> false
            MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> true
            else -> return false
        }
        return sampleRate == SAMPLE_RATE && enhanced == this.enhanced && surround == this.surround
    }

    fun read(context: Context): ByteArray = context.resources.openRawResource(resource).use { it.readBytes() }

    companion object {
        const val SAMPLES = 1536
        private const val SAMPLE_RATE = 48_000
    }
}
