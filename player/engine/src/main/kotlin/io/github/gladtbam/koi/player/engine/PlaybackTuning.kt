package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.SubtitleResolution

/** 设置里替设备档位做的决定，默认都是自动。开始播放时读一次，播放中不变。 */
data class PlaybackTuning(
    val subtitleResolution: SubtitleResolution = SubtitleResolution.AUTO,
)
