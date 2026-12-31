package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 高于 16 位的声音的输出，见 [FullDepthAudio]。声音原样交给 [sink]，不经过 [AudioEffects] 的处理链，
 * 所以认片头片尾要的声音（见 [SourceSoundAudioProcessor]）在这里听。
 *
 * 系统开不了这种输出时记下来，让播放器重新选一次：换成 16 位接着播，不算播放失败。
 */
@OptIn(UnstableApi::class)
internal class FullDepthAudioSink(
    sink: AudioSink,
    private val fullDepth: FullDepthAudio,
    private val episodeSound: () -> EpisodeSound?,
) : ForwardingAudioSink(sink) {
    private val printer = SoundPrinter()
    private var samples = ShortArray(0)
    private var encoding = Format.NO_VALUE

    /** 送来的时间比片子里的时间多出来的。 */
    private var offsetUs = 0L

    /** 从头播放、跳转或换了格式以后还没有声音。 */
    private var atStart = true

    /** 听过了、输出还没全部收下的那一段，下次还是它来。 */
    private var heard: ByteBuffer? = null

    override fun configure(config: AudioSink.AudioSinkConfig) {
        super.configure(config)
        encoding = config.format.pcmEncoding
        printer.configure(config.format.sampleRate, config.format.channelCount)
        atStart = true
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        offsetUs = outputStreamOffsetUs
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (buffer !== heard) {
            heard = buffer
            listen(buffer, presentationTimeUs - offsetUs)
        }
        val taken = try {
            super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        } catch (e: AudioSink.InitializationException) {
            fullDepth.onRefused()
            throw AudioSink.InitializationException(e.message.orEmpty(), e.audioTrackState, e.format, true, e)
        }
        if (taken) heard = null
        return taken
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
        heard = null
    }

    private fun listen(buffer: ByteBuffer, positionUs: Long) {
        if (atStart) {
            atStart = false
            printer.listener = episodeSound()
            printer.moveTo(positionUs)
        }
        if (printer.listener == null) return
        val length = toPcm16(buffer, encoding)
        printer.add(samples, length)
    }

    /** 把 [buffer] 里的采样换成 16 位放进 [samples]，返回有几个。不移动 [buffer] 的位置。 */
    private fun toPcm16(buffer: ByteBuffer, encoding: Int): Int {
        val bytes = when (encoding) {
            C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_32BIT -> 4
            C.ENCODING_PCM_24BIT -> 3
            else -> return 0
        }
        val input = buffer.slice().order(ByteOrder.LITTLE_ENDIAN)
        val length = input.remaining() / bytes
        if (samples.size < length) samples = ShortArray(length)
        for (i in 0 until length) {
            samples[i] = if (encoding == C.ENCODING_PCM_FLOAT) {
                (input.getFloat(i * bytes) * FULL_SCALE).toInt().coerceIn(-FULL_SCALE, FULL_SCALE - 1).toShort()
            } else {
                // 只要最高的 16 位
                input.getShort((i + 1) * bytes - 2)
            }
        }
        return length
    }

    private companion object {
        const val FULL_SCALE = 32_768
    }
}
