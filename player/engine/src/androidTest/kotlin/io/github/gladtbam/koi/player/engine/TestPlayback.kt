package io.github.gladtbam.koi.player.engine

import android.content.Context
import io.github.gladtbam.koi.core.model.AudioPassthrough
import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.LeadingSilence
import io.github.gladtbam.koi.core.model.PcmChannels
import io.github.gladtbam.koi.core.model.SubtitleResolution

/** 和播放页用的一样的播放器，不连服务器。在主线程上调用。 */
internal fun testPlayback(context: Context, fullDepthAudio: Boolean = false): KoiPlayback =
    KoiPlayerFactory(context, DeviceTier.detect(context), { _, _ -> emptyList() }).create(
        PlaybackTuning(
            SubtitleResolution.entries.first(),
            BufferSize.entries.first(),
            bufferToStorage = false,
            bufferVolumeId = null,
            PcmChannels.AUTO,
            AudioPassthrough(),
            dolbyDigital = false,
            fullDepthAudio = fullDepthAudio,
            LeadingSilence.OFF,
            longerRebuffer = true,
        ),
    )
