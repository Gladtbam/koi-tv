package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.LeadingSilence
import io.github.gladtbam.koi.player.engine.PlaybackAdjustments
import io.github.gladtbam.koi.player.engine.PlaybackTuning

// 播放设置里交给播放引擎的几项。普通播放页和投屏都从这里拿，加了新的一项两边一起有

internal fun PlaybackSettings.toTuning() = PlaybackTuning(
    subtitleResolution = subtitleResolution,
    bufferSize = bufferSize,
    bufferToStorage = bufferToStorage,
    bufferVolumeId = bufferVolume?.id,
    pcmChannels = pcmChannels,
    passthrough = audioPassthrough,
    dolbyDigital = dolbyDigitalOutput,
    fullDepthAudio = fullDepthAudio,
    leadingSilence = leadingSilence,
    // 没有设置可以关，只有跟着一起看的组时不多攒，见 [inGroup]
    longerRebuffer = true,
)

/**
 * 跟着一起看的组时不送开头的静音：送的时候画面停着等，会落在组后面，跳过去追上又要再送一次，没完没了。
 * 卡住了也不多攒：全组都停下来等。
 */
internal fun PlaybackTuning.inGroup(following: Boolean) =
    if (following) copy(leadingSilence = LeadingSilence.OFF, longerRebuffer = false) else this

internal fun PlaybackSettings.toAdjustments() = PlaybackAdjustments(
    volumeLeveling = volumeLeveling,
    nightMode = nightMode,
    dialogueBoost = dialogueBoost,
    subtitleLook = subtitleLook,
    audioDelays = audioDelays,
    fasterSeeking = fasterSeeking,
)
