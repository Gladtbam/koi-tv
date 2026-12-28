package io.github.gladtbam.koi.player.engine

import androidx.media3.common.audio.AudioProcessor
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.StereoSide

/**
 * 解码出来的 PCM 在输出前依次经过的处理：只听左或右声道（只管立体声）、对白增强（只管多声道）、夜间模式、统一各片音量和音量增强，关着时都不改动声音。
 *
 * 处理到一半的声音留在处理器里，两个地方不能共用一组：[pcm] 给直接输出 PCM 的那一路，
 * [dolbyDigital] 给编成 AC-3 的那一路，见 [DolbyDigitalAudioSink]。设置同时改两组，在主线程上改，马上生效。
 *
 * 限制了 PCM 的声道数（[maxPcmChannels]）时，直接输出 PCM 的那一路把多出来的声道混掉；
 * 编成 AC-3 的那一路固定是 5.1，由功放分给各个喇叭，不受限制。
 */
internal class AudioEffects(maxPcmChannels: Int? = null) {
    val pcm = Chain(maxPcmChannels)
    val dolbyDigital = Chain()
    private val chains = listOf(pcm, dolbyDigital)
    private val levelers = chains.map { it.volumeBoost.leveler }

    var stereoSide: StereoSide = StereoSide.BOTH
        set(value) {
            if (field != value) relevel()
            field = value
            chains.forEach { it.stereoSide.side = value }
        }

    var dialogueBoost: DialogueBoost = DialogueBoost.OFF
        set(value) {
            if (field != value) relevel()
            field = value
            chains.forEach { it.dialogueBoost.level = value }
        }

    var nightMode: Boolean = false
        set(value) {
            if (field != value) relevel()
            field = value
            chains.forEach { it.nightMode.enabled = value }
        }

    var volumeBoostDb: Int = 0
        set(value) {
            field = value
            chains.forEach { it.volumeBoost.boostDb = value }
        }

    /** 见 [VolumeLeveler]。 */
    var volumeLeveling: Boolean = false
        set(value) {
            field = value
            levelers.forEach { it.enabled = value }
        }

    /** 以前量到的响度，开始播放之前设。 */
    var knownLoudness: Float? = null
        set(value) {
            field = value
            levelers.forEach { it.known = value }
        }

    /** 这次量到的响度，见 [VolumeLeveler.measured]。 */
    val measuredLoudness: Float? get() = levelers.firstNotNullOfOrNull { it.measured }

    /** 为了统一音量调了几分贝，没有起作用时为 null。 */
    val leveledDb: Float? get() = levelers.firstOrNull { it.active }?.gainDb

    /** 换了音轨、改了会影响响度的设置：重新量。 */
    fun relevel() = levelers.forEach { it.startOver() }

    class Chain(maxChannels: Int? = null) {
        internal val stereoSide = StereoSideAudioProcessor()
        internal val dialogueBoost = DialogueBoostAudioProcessor()
        internal val nightMode = NightModeAudioProcessor()
        internal val volumeBoost = VolumeBoostAudioProcessor()

        // 对白增强和夜间模式要抬高中置声道，在混之前做；统一音量和音量增强看混完的声音，在最后
        val processors: List<AudioProcessor> =
            listOfNotNull(stereoSide, dialogueBoost, nightMode, maxChannels?.let(::DownmixAudioProcessor), volumeBoost)
    }
}
