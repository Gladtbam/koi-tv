package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi

/** 处理链的第一个：听片源本来的声音，不改动。交给 [leveler] 量响度，给 [episodeSound] 算指纹。 */
@OptIn(UnstableApi::class)
internal class SourceSoundAudioProcessor(
    private val leveler: VolumeLeveler,
    private val foldLoss: (channels: Int) -> Float,
    private val episodeSound: () -> EpisodeSound?,
) : Pcm16AudioProcessor() {
    private val printer = SoundPrinter()
    private var sampleRate = 0
    private var channels = 0

    /** 每次跳转、换输出设备后重新问，用到时才问。 */
    private var foldLossDb: Float? = null

    override fun supports(channelCount: Int): Boolean = true

    override fun configure(sampleRate: Int, channelCount: Int) {
        this.sampleRate = sampleRate
        channels = channelCount
        printer.configure(sampleRate, channelCount)
        restart()
    }

    override fun process(samples: ShortArray, length: Int) {
        val loss = if (leveler.enabled) foldLossDb ?: foldLoss(channels).also { foldLossDb = it } else 0f
        leveler.measure(samples, length, sampleRate, channels, loss)
        if (printer.listener != null) printer.add(samples, length)
    }

    /** 跳转、换流以后从 [streamMetadata] 里写的位置接着听。 */
    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        super.onFlush(streamMetadata)
        printer.listener = episodeSound()
        printer.moveTo(streamMetadata.positionOffsetUs)
    }

    override fun restart() {
        foldLossDb = null
        leveler.onDiscontinuity()
    }

    override fun onReset() {
        super.onReset()
        leveler.idle()
    }
}
