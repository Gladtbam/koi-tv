package io.github.gladtbam.koi.feature.player

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.workTitle
import io.github.gladtbam.koi.player.engine.TranscodeReason

/** 控制栏左上角：片名、第几集，下面写着不记录、由服务器转码这些和平时不一样的地方。 */
@Composable
internal fun PlayerTitles(state: PlayerUiState.Ready) {
    val item = state.item
    OsdTitle(workTitle(item), MaterialTheme.typography.headlineMedium)
    val isEpisode = item.type == MediaType.EPISODE && item.seriesName != null
    val episodeText = if (isEpisode) joinWithDot(listOfNotNull(episodeCode(item), item.name)) else null
    val subtitle = joinWithDot(listOfNotNull(episodeText, filmPartText(item)))
    if (subtitle.isNotEmpty()) OsdTitle(subtitle, MaterialTheme.typography.titleMedium, secondary = true)
    if (!state.recorded) TitleNote(stringResource(R.string.player_not_recorded))
    state.serverStream?.let { TitleNote(serverStreamText(it)) }
}

@Composable
private fun TitleNote(text: String) =
    OsdTitle(text, MaterialTheme.typography.labelLarge, secondary = true, modifier = Modifier.padding(top = 4.dp))

/** 比如“服务器转码·设备解不了这个视频”。 */
@Composable
private fun serverStreamText(info: ServerStreamInfo): String {
    val method = stringResource(
        if (info.remux) R.string.player_server_remux else R.string.player_server_transcode,
    )
    return joinWithDot(listOf(method, stringResource(info.reason.textRes())))
}

/** 为什么要服务器转码。 */
@StringRes
internal fun TranscodeReason.textRes(): Int = when (this) {
    TranscodeReason.CONTAINER -> R.string.player_transcode_reason_container
    TranscodeReason.VIDEO -> R.string.player_transcode_reason_video
    TranscodeReason.AUDIO -> R.string.player_transcode_reason_audio
    TranscodeReason.EXTERNAL_AUDIO -> R.string.player_transcode_reason_external_audio
    TranscodeReason.PLAYBACK_FAILED -> R.string.player_transcode_reason_playback_failed
    TranscodeReason.SLOW_DECODING -> R.string.player_transcode_reason_slow_decoding
    TranscodeReason.HDR_TO_SDR -> R.string.player_transcode_reason_hdr_to_sdr
    TranscodeReason.DECODING_CHOICE -> R.string.player_transcode_reason_decoding_choice
    TranscodeReason.QUALITY -> R.string.player_transcode_reason_quality
    TranscodeReason.BANDWIDTH -> R.string.player_transcode_reason_bandwidth
}
