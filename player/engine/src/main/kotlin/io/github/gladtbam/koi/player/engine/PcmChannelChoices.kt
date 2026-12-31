package io.github.gladtbam.koi.player.engine

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioProfile
import android.media.AudioTrack
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import io.github.gladtbam.koi.core.model.PcmChannels
import io.github.gladtbam.koi.core.model.SoundOutputKind

/**
 * 解码后的 PCM 最多能分开输出几个声道，至少是 2。要问系统的音频服务，不要在主线程调用。
 *
 * 不用 Media3 的 AudioCapabilities.maxChannelCount：Android 10 到 12 的电视上它总是 10，Android 13 起把直通的
 * 杜比、DTS 也算在里面，只接了立体声的也会说成 5.1、7.1。
 *
 * [chosen] 是用户选的输出设备，见 [SoundOutputChoice]；有时只看它的。
 */
@OptIn(UnstableApi::class)
fun maxPcmChannels(context: Context, chosen: AudioDeviceInfo? = null): Int {
    if (chosen != null) return maxOf(STEREO, chosen.pcmChannels() ?: STEREO)
    val audio = context.getSystemService(AudioManager::class.java) ?: return STEREO
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val attributes = AudioAttributes.DEFAULT.getPlatformAudioAttributes()
        return maxOf(STEREO, audio.getDirectProfilesForAttributes(attributes).pcmChannels() ?: STEREO)
    }
    return maxPcmChannels(
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { soundOutput(it).kind to it.pcmChannels() },
    )
}

/** 接着的几个设备 [devices]（各自能输出几个声道，不知道时为 null）里，出声的多半是哪个：接了蓝牙、USB 或耳机时声音会去那里。 */
internal fun maxPcmChannels(devices: List<Pair<SoundOutputKind, Int?>>): Int =
    maxOf(STEREO, likelyActive(devices).mapNotNull { it.second }.maxOrNull() ?: STEREO)

private fun <T> likelyActive(devices: List<Pair<SoundOutputKind, T>>): List<Pair<SoundOutputKind, T>> =
    ACTIVE_FIRST.firstNotNullOfOrNull { kinds -> devices.filter { it.first in kinds }.ifEmpty { null } } ?: devices

/**
 * 出声的设备能不能按原来的精度输出 [format]，[chosen] 同 [maxPcmChannels]。要问系统的音频服务，不要在主线程调用。
 *
 * 多声道的还要系统说能直接输出：不能时系统不报错，把声音交给混音器，多半混成立体声，不如 16 位的 5.1。
 * 系统说的是它默认的那个设备，声音另外指定了设备（[forced]）时问不到，当作不能。
 */
internal fun takesFullDepth(context: Context, chosen: AudioDeviceInfo?, forced: Boolean, format: Format): Boolean =
    takesFullDepth(context, chosen) && (format.channelCount <= STEREO || (!forced && takesFloatDirectly(format)))

/** Android 10 才能问，之前的当作不能。 */
@OptIn(UnstableApi::class)
private fun takesFloatDirectly(format: Format): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    val mask = Util.getAudioTrackChannelConfig(format.channelCount)
    if (mask == AudioFormat.CHANNEL_INVALID || format.sampleRate <= 0) return false
    val output = try {
        AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setChannelMask(mask)
            .setSampleRate(format.sampleRate)
            .build()
    } catch (_: IllegalArgumentException) {
        return false
    }
    return AudioTrack.isDirectPlaybackSupported(output, AudioAttributes.DEFAULT.getPlatformAudioAttributes())
}

private fun takesFullDepth(context: Context, chosen: AudioDeviceInfo?): Boolean {
    if (chosen != null) return takesMoreThan16Bits(chosen.encodings)
    val audio = context.getSystemService(AudioManager::class.java) ?: return false
    val devices = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { soundOutput(it).kind to it.encodings }
    return likelyActive(devices).any { takesMoreThan16Bits(it.second) }
}

private fun AudioDeviceInfo.pcmChannels(): Int? {
    // 有各个格式的声道数时只看 PCM 的；更早的系统只有所有格式合在一起的
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && audioProfiles.isNotEmpty()) return audioProfiles.pcmChannels()
    return (channelCounts.toList() + channelMasks.map(Integer::bitCount)).maxOrNull()
}

@OptIn(UnstableApi::class)
private fun List<AudioProfile>.pcmChannels(): Int? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    return filter { it.format in PCM_ENCODINGS }
        .flatMap { it.channelMasks.toList() + it.channelIndexMasks.toList() }
        .maxOfOrNull(Integer::bitCount)
}

/** 设备报告最多 [reported] 个声道时能选的：不比它多，立体声总能选。 */
fun pcmChannelChoices(reported: Int): List<PcmChannels> =
    PcmChannels.entries.filter { (it.maxChannels ?: STEREO) <= maxOf(STEREO, reported) }

private const val STEREO = 2

private val ACTIVE_FIRST = listOf(
    setOf(SoundOutputKind.BLUETOOTH),
    setOf(SoundOutputKind.USB, SoundOutputKind.WIRED),
    setOf(SoundOutputKind.HDMI, SoundOutputKind.ARC, SoundOutputKind.DIGITAL),
)

/** 和 AudioFormat 的值相同；它的几个常量是后来的系统才加上的。 */
@OptIn(UnstableApi::class)
private val PCM_ENCODINGS =
    setOf(C.ENCODING_PCM_8BIT, C.ENCODING_PCM_16BIT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT)
