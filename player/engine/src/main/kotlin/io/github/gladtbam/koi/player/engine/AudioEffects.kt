package io.github.gladtbam.koi.player.engine

import android.os.Build
import androidx.media3.common.audio.AudioProcessor
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.Loudness
import io.github.gladtbam.koi.core.model.StereoSide

/**
 * 解码出来的 PCM 在输出前依次经过的处理：只听左或右声道（只管立体声）、对白增强（只管多声道）、夜间模式、统一各片音量和音量增强，关着时都不改动声音。
 *
 * 处理到一半的声音留在处理器里，两个地方不能共用一组：[pcm] 给直接输出 PCM 的那一路，
 * [dolbyDigital] 给编成 AC-3 的那一路，见 [DolbyDigitalAudioSink]。设置同时改两组，在主线程上改，马上生效。
 *
 * 限制了 PCM 的声道数（[maxPcmChannels]）时，直接输出 PCM 的那一路把多出来的声道混掉；
 * 编成 AC-3 的那一路固定是 5.1，由功放分给各个喇叭，不受限制。
 *
 * 响度两组合起来量（[leveler]）：同时只有一组在用，播放中换组时接着量。
 */
internal class AudioEffects(
    maxPcmChannels: Int? = null,
    /** 设备能分开输出几个声道，见 [io.github.gladtbam.koi.player.engine.maxPcmChannels]。在播放线程上问。 */
    outputChannels: () -> Int = { Int.MAX_VALUE },
) {
    private val leveler = VolumeLeveler()

    /** 边播边记这一集的声音，见 [EpisodeSound]。开始播放之前设。 */
    @Volatile
    var episodeSound: EpisodeSound? = null

    val pcm = Chain(maxPcmChannels) { foldLossDb(it, maxPcmChannels, Build.VERSION.SDK_INT, outputChannels) }
    val dolbyDigital = Chain()
    private val chains = listOf(pcm, dolbyDigital)

    /** 从不改动声音变成会改动，或者反过来，见 [alters]。在主线程上调用。 */
    var onAlteringChanged: () -> Unit = {}

    var stereoSide: StereoSide = StereoSide.BOTH
        set(value) = altering {
            field = value
            chains.forEach { it.stereoSide.side = value }
        }

    var dialogueBoost: DialogueBoost = DialogueBoost.OFF
        set(value) = altering {
            field = value
            chains.forEach { it.dialogueBoost.level = value }
        }

    var nightMode: Boolean = false
        set(value) = altering {
            field = value
            chains.forEach { it.nightMode.enabled = value }
        }

    var volumeBoostDb: Int = 0
        set(value) = altering {
            field = value
            chains.forEach { it.volumeBoost.boostDb = value }
        }

    /** 见 [VolumeLeveler]。 */
    var volumeLeveling: Boolean
        get() = leveler.enabled
        set(value) = altering { leveler.enabled = value }

    /** 以前量到的响度，开始播放之前设。 */
    var knownLoudness: Loudness? by leveler::known

    /** 到现在为止认为有多响，见 [VolumeLeveler.current]。 */
    val measuredLoudness: Loudness? get() = leveler.current

    /** 为了统一音量调了几分贝，没有起作用时为 null。 */
    val leveledDb: Float? get() = leveler.adjustDb

    /** 现在的设置会不会改动 [channels] 个声道的声音。把声道混少不算。 */
    fun alters(channels: Int): Boolean = nightMode || volumeLeveling || volumeBoostDb != 0 ||
        if (channels > 2) dialogueBoost != DialogueBoost.OFF else stereoSide != StereoSide.BOTH

    private inline fun altering(change: () -> Unit) {
        val before = alters(STEREO) to alters(SURROUND)
        change()
        if (alters(STEREO) to alters(SURROUND) != before) onAlteringChanged()
    }

    /** 换了音轨：重新量。 */
    fun relevel() = leveler.startOver()

    inner class Chain(maxChannels: Int? = null, foldLoss: (channels: Int) -> Float = { 0f }) {
        private val sourceSound = SourceSoundAudioProcessor(leveler, foldLoss) { episodeSound }
        internal val stereoSide = StereoSideAudioProcessor()
        internal val dialogueBoost = DialogueBoostAudioProcessor()
        internal val nightMode = NightModeAudioProcessor()
        internal val volumeBoost = VolumeBoostAudioProcessor(leveler)

        // 响度和指纹都要片源本来的声音，在最前；对白增强和夜间模式要抬高中置声道，在混之前做；调音量要压住混完以后的峰值，在最后
        val processors: List<AudioProcessor> =
            listOfNotNull(
                sourceSound,
                stereoSide,
                dialogueBoost,
                nightMode,
                maxChannels?.let(::DownmixAudioProcessor),
                volumeBoost,
            )
    }

    private companion object {
        const val STEREO = 2
        const val SURROUND = 6
    }
}
