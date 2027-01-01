package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.ui.MediaNumbers
import io.github.gladtbam.koi.core.ui.streamQualityText

/** 播放页自己给的提示 [notice] 怎么说。 */
@Composable
internal fun noticeText(notice: PlayerNotice, state: PlayerUiState.Ready): String = when (notice) {
    PlayerNotice.NO_NEXT ->
        stringResource(
            if (state.item.type == MediaType.EPISODE) R.string.player_no_next_episode else R.string.player_no_next_item,
        )
    PlayerNotice.NO_PREVIOUS ->
        stringResource(
            if (state.item.type == MediaType.EPISODE) {
                R.string.player_no_previous_episode
            } else {
                R.string.player_no_previous_item
            },
        )
    PlayerNotice.LOOKUP_FAILED -> stringResource(R.string.player_episode_lookup_failed)
    PlayerNotice.QUEUED_NEXT -> stringResource(R.string.player_queued_next)
    PlayerNotice.QUEUED_LAST -> stringResource(R.string.player_queued_last)
    PlayerNotice.QUEUE_LOCKED_IN_GROUP -> stringResource(R.string.player_queue_locked)
    PlayerNotice.QUEUE_ITEM_SKIPPED -> stringResource(R.string.player_queue_item_skipped)
    PlayerNotice.BANDWIDTH_LOWERED -> stringResource(
        R.string.player_bandwidth_lowered,
        state.bandwidth?.let { MediaNumbers.bitrate(it) }.orEmpty(),
        streamQualityText(state.quality),
    )
    PlayerNotice.SLOW_DECODING_TRANSCODED -> stringResource(R.string.player_slow_decoding_transcoded)
    PlayerNotice.CONNECTIONS_REFUSED -> stringResource(R.string.player_connections_refused)
    PlayerNotice.SLOW_DECODING -> stringResource(R.string.player_slow_decoding)
    PlayerNotice.SUBTITLE_DOWNLOADED -> stringResource(R.string.player_subtitle_downloaded)
    PlayerNotice.NO_SUBTITLE_LINE -> stringResource(R.string.player_no_subtitle_line)
    PlayerNotice.SUBTITLE_ADDED -> stringResource(R.string.player_subtitle_added_notice)
    PlayerNotice.SPEED_LOCKED_IN_GROUP -> stringResource(R.string.player_speed_locked)
    PlayerNotice.CHILD_LOCK_OFF -> stringResource(R.string.player_child_lock_off)
    PlayerNotice.FRAME_STEP_IN_GROUP -> stringResource(R.string.player_frame_step_locked)
    PlayerNotice.HANDOVER_IN_GROUP -> stringResource(R.string.player_handover_in_group)
    PlayerNotice.HANDOVER_FAILED -> stringResource(R.string.player_handover_failed)
    PlayerNotice.HEADPHONES_DISCONNECTED -> stringResource(R.string.player_headphones_disconnected)
    PlayerNotice.NIGHT_BEGAN -> stringResource(R.string.player_night_began)
    PlayerNotice.NIGHT_ENDED -> stringResource(R.string.player_night_ended)
    PlayerNotice.FAVORITE_ADDED -> stringResource(
        if (state.item.seriesId != null) R.string.player_series_favorite_added else R.string.player_favorite_added,
    )
    PlayerNotice.FAVORITE_REMOVED -> stringResource(
        if (state.item.seriesId != null) R.string.player_series_favorite_removed else R.string.player_favorite_removed,
    )
    PlayerNotice.FAVORITE_FAILED -> stringResource(R.string.player_favorite_failed)
    PlayerNotice.SCREENSHOT_SAVED -> stringResource(R.string.player_screenshot_saved)
    PlayerNotice.SCREENSHOT_REFUSED -> stringResource(R.string.player_screenshot_refused)
    PlayerNotice.SCREENSHOT_FAILED -> stringResource(R.string.player_screenshot_failed)
    PlayerNotice.SWITCH_FAILED -> stringResource(
        when {
            state.switchError == ServerError.TRANSCODE_NOT_ALLOWED -> R.string.player_switch_failed_not_allowed
            state.switchError?.isUnreachable == true -> R.string.player_switch_failed_unreachable
            else -> R.string.player_switch_failed
        },
    )
}
