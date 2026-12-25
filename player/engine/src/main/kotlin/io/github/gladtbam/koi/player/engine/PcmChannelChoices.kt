package io.github.gladtbam.koi.player.engine

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import io.github.gladtbam.koi.core.model.PcmChannels

/** 设备报告的、解码后的 PCM 最多输出几个声道。要问系统的音频服务，不要在主线程调用。 */
@OptIn(UnstableApi::class)
fun maxPcmChannels(context: Context): Int =
    AudioCapabilities.getCapabilities(context, AudioAttributes.DEFAULT, null).maxChannelCount

/** 设备报告最多 [reported] 个声道时能选的：不比它多，立体声总能选。 */
fun pcmChannelChoices(reported: Int): List<PcmChannels> =
    PcmChannels.entries.filter { (it.maxChannels ?: STEREO) <= maxOf(STEREO, reported) }

private const val STEREO = 2
