package io.github.gladtbam.koi.feature.settings.category

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.PlayingClock
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.feature.settings.R

/** “续播时后退”可以选的秒数，0 是不退。 */
internal val RESUME_REWIND_OPTIONS = listOf(0, 5, 10, 30)

@Composable
internal fun bufferSizeText(size: BufferSize): String = stringResource(
    when (size) {
        BufferSize.AUTO -> R.string.settings_buffer_auto
        BufferSize.LARGE -> R.string.settings_buffer_large
        BufferSize.MAX -> R.string.settings_buffer_max
    },
)

internal fun skipModeText(mode: SkipMode): Pair<Int, Int> = when (mode) {
    SkipMode.ASK -> R.string.settings_skip_ask to R.string.settings_skip_ask_detail
    SkipMode.AUTO -> R.string.settings_skip_auto to R.string.settings_skip_auto_detail
    SkipMode.NEVER -> R.string.settings_skip_never to R.string.settings_skip_never_detail
}

internal fun playingClockText(clock: PlayingClock): Pair<Int, Int> = when (clock) {
    PlayingClock.OFF -> R.string.settings_playing_clock_off to R.string.settings_playing_clock_off_detail
    PlayingClock.ON_THE_HOUR -> R.string.settings_playing_clock_hour to R.string.settings_playing_clock_hour_detail
    PlayingClock.ALWAYS -> R.string.settings_playing_clock_always to R.string.settings_playing_clock_always_detail
}

internal fun hdrVideoText(mode: HdrVideoMode): Pair<Int, Int> = when (mode) {
    HdrVideoMode.AUTO -> R.string.hdr_video_auto to R.string.hdr_video_auto_detail
    HdrVideoMode.ORIGINAL -> R.string.hdr_video_original to R.string.hdr_video_original_detail
    HdrVideoMode.SDR_ON_DEVICE -> R.string.hdr_video_device to R.string.hdr_video_device_detail
    HdrVideoMode.SDR_ON_SERVER -> R.string.hdr_video_sdr to R.string.hdr_video_sdr_detail
}
