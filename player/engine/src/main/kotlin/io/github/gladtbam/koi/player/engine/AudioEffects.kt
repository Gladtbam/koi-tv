package io.github.gladtbam.koi.player.engine

import androidx.media3.common.audio.AudioProcessor
import io.github.gladtbam.koi.core.model.DialogueBoost

/**
 * 解码出来的 PCM 在输出前依次经过的处理：对白增强（只管多声道）、夜间模式、音量增强，关着时都不改动声音。
 *
 * 处理到一半的声音留在处理器里，两个地方不能共用一组：[pcm] 给直接输出 PCM 的那一路，
 * [dolbyDigital] 给编成 AC-3 的那一路，见 [DolbyDigitalAudioSink]。设置同时改两组，在主线程上改，马上生效。
 */
internal class AudioEffects {
    val pcm = Chain()
    val dolbyDigital = Chain()
    private val chains = listOf(pcm, dolbyDigital)

    var dialogueBoost: DialogueBoost = DialogueBoost.OFF
        set(value) {
            field = value
            chains.forEach { it.dialogueBoost.level = value }
        }

    var nightMode: Boolean = false
        set(value) {
            field = value
            chains.forEach { it.nightMode.enabled = value }
        }

    var volumeBoostDb: Int = 0
        set(value) {
            field = value
            chains.forEach { it.volumeBoost.boostDb = value }
        }

    class Chain {
        internal val dialogueBoost = DialogueBoostAudioProcessor()
        internal val nightMode = NightModeAudioProcessor()
        internal val volumeBoost = VolumeBoostAudioProcessor()
        val processors: List<AudioProcessor> = listOf(dialogueBoost, nightMode, volumeBoost)
    }
}
