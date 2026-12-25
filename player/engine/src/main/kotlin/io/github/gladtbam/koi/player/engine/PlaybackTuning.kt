package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.PcmChannels
import io.github.gladtbam.koi.core.model.SubtitleResolution

/** 设置里替设备档位做的决定，默认都是自动。开始播放时读一次，播放中不变。 */
data class PlaybackTuning(
    val subtitleResolution: SubtitleResolution = SubtitleResolution.AUTO,
    /** 这台设备没有选的那一档时按自动。 */
    val bufferSize: BufferSize = BufferSize.AUTO,
    /** 解码后的声音最多输出几个声道，直通和编成 AC-3 的不受影响。 */
    val pcmChannels: PcmChannels = PcmChannels.AUTO,
)
