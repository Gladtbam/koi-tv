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

    /** [configure] 过的格式。 */
    private var applied = AudioProcessor.AudioFormat.NOT_SET

    /** 这种声道数要不要处理；返回 false 时不经过这个处理器。 */
    protected abstract fun supports(channelCount: Int): Boolean

    /** 用新的格式从头处理。 */
    protected abstract fun configure(sampleRate: Int, channelCount: Int)

    /** 处理 [samples] 的前 [length] 个采样（各声道交错排列）。 */
    protected abstract fun process(samples: ShortArray, length: Int)

    /** 跳转、换流之后从头算。 */
    protected abstract fun restart()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val accepted = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT && supports(inputAudioFormat.channelCount)
        return if (accepted) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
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

    // 新的格式到这里才用上：[onConfigure] 之后可能还有旧格式的数据没处理完
    override fun onFlush() {
        if (inputAudioFormat == applied || inputAudioFormat == AudioProcessor.AudioFormat.NOT_SET) return restart()
        applied = inputAudioFormat
        configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) = onFlush()

    override fun onReset() {
        applied = AudioProcessor.AudioFormat.NOT_SET
        restart()
    }
}
