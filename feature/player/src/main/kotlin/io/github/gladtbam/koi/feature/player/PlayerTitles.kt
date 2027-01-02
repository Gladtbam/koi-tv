package io.github.gladtbam.koi.feature.player

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.ui.TitleLogo
import io.github.gladtbam.koi.core.ui.TitleLogoImage
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.notSpoken
import io.github.gladtbam.koi.core.ui.seriesTitle
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.workTitle
import io.github.gladtbam.koi.player.engine.TranscodeReason

/** 控制栏左上角：片名、第几集，下面写着不记录、由服务器转码这些和平时不一样的地方。 */
@Composable
internal fun PlayerTitles(state: PlayerUiState.Ready, logo: TitleLogo?) {
    val item = state.item
    val title = workTitle(item)
    if (logo == null) {
        OsdTitle(title, MaterialTheme.typography.headlineMedium)
    } else {
        TitleLogoImage(logo, Alignment.CenterStart, Modifier.padding(bottom = 8.dp), onVideo = true)
    }
    val isEpisode = item.type == MediaType.EPISODE && item.seriesName != null
    val episodeText = if (isEpisode) joinWithDot(listOfNotNull(episodeCode(item), item.name)) else null
    val subtitle = joinWithDot(listOfNotNull(title.takeIf { logo != null }, episodeText, filmPartText(item)))
    // 有标志图时片名只写在这一行里，不用次要的灰色
    if (subtitle.isNotEmpty()) OsdTitle(subtitle, MaterialTheme.typography.titleMedium, secondary = logo == null)
    if (!state.recorded) TitleNote(stringResource(R.string.player_not_recorded))
    state.serverStream?.let { TitleNote(serverStreamText(it)) }
}

/** [NewItemTitle] 占的高度，写成两行也够。 */
internal val NewItemTitleRoom = 72.dp

/** 自己换到了下一集时，在控制栏片名的位置写几秒是第几集、叫什么。读屏念画面本身的片名，这里不念。 */
@Composable
internal fun BoxScope.NewItemTitle(item: MediaItem) {
    val isEpisode = item.type == MediaType.EPISODE && item.seriesName != null
    val title = if (isEpisode) listOfNotNull(episodeCode(item), item.name) else listOf(workTitle(item))
    OsdTitle(
        joinWithDot(title + listOfNotNull(filmPartText(item))),
        MaterialTheme.typography.titleLarge,
        Modifier
            .align(Alignment.TopStart)
            .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical)
            .fillMaxWidth(0.6f)
            .notSpoken(),
    )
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

/** 控制栏和暂停时的标志图有多高。 */
internal val PlayerLogoHeight = 56.dp

/** 焦点在画面上时读屏念的：片名，单集前面加上剧名和集号。 */
@Composable
internal fun spokenTitle(item: MediaItem): String =
    if (item.type == MediaType.EPISODE) spokenList(seriesTitle(item), episodeCode(item), item.name) else workTitle(item)

/** 播放信息和诊断报告里写的名字，单集带上剧名和第几集。 */
@Composable
internal fun nameForReport(item: MediaItem): String = if (item.type == MediaType.EPISODE && item.seriesName != null) {
    listOfNotNull(item.seriesName, episodeCode(item), item.name).joinToString(" ")
} else {
    item.name
}
