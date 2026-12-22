package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 就地修改 16 位 PCM 的音频处理器：格式不变，采样数不变，子类只管改采样。 */
@OptIn(UnstableApi::class)
internal abstract class Pcm16AudioProcessor : BaseAudioProcessor() {
    private var scratch = ShortArray(0)

    /** 用新的格式从头处理；返回 false 时这种格式不经过这个处理器。 */
    protected abstract fun configure(sampleRate: Int, channelCount: Int): Boolean

    /** 处理 [samples] 的前 [length] 个采样（各声道交错排列）。 */
    protected abstract fun process(samples: ShortArray, length: Int)

    /** 跳转、换流之后从头算。 */
    protected abstract fun restart()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        if (!configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)) return AudioProcessor.AudioFormat.NOT_SET
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val count = size / 2
        if (scratch.size < count) scratch = ShortArray(count)
        inputBuffer.slice().order(ByteOrder.nativeOrder()).asShortBuffer().get(scratch, 0, count)
        inputBuffer.position(inputBuffer.limit())
        process(scratch, count)
        val output = replaceOutputBuffer(size)
        output.asShortBuffer().put(scratch, 0, count)
        output.position(count * 2)
        output.flip()
    }

    override fun onFlush() = restart()

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) = restart()

    override fun onReset() = restart()
}
