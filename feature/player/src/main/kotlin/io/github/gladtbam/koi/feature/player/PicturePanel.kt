package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.model.PictureBrightness
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.TrackListItem
import io.github.gladtbam.koi.player.engine.DecodingAbility
import kotlin.math.roundToInt

/**
 * 右侧的画面面板：画面比例和视频解码方式按剧记住，亮度对所有视频都一样。换比例、调亮度时面板不收起；
 * 换解码方式要从当前位置重新加载，面板跟着收起。
 */
@Composable
internal fun PicturePanel(
    state: PlayerUiState.Ready,
    blackBars: BlackBarState,
    onSelectSize: (PictureSize) -> Unit,
    onBrightnessChange: (percent: Int) -> Unit,
    onSelectDecoding: (VideoDecoding) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedFocus = remember { FocusRequester() }
    FocusOnOpen(selectedFocus)
    PanelColumn(stringResource(UiR.string.ui_control_picture), modifier) {
        item(key = "size-title") { SectionTitle(stringResource(R.string.player_picture_size)) }
        items(PictureSize.entries, key = { it }) { size ->
            val selected = size == state.pictureSize
            TrackListItem(
                headline = stringResource(size.label()),
                supporting = if (size == PictureSize.TRIM && selected) {
                    blackBars.text()
                } else {
                    stringResource(size.detail())
                },
                selected = selected,
                onClick = { onSelectSize(size) },
                modifier = if (selected) Modifier.focusRequester(selectedFocus) else Modifier,
            )
        }
        item(key = "brightness-title") { SectionTitle(stringResource(R.string.player_picture_brightness)) }
        item(key = "brightness") {
            val percent = state.pictureBrightnessPercent
            val dimmed = percent < PictureBrightness.DEFAULT_PERCENT
            // 按住方向键时按键来得比界面刷新快，不用界面上显示的值算
            val current by rememberUpdatedState(percent)
            AdjustItem(
                title = stringResource(R.string.player_picture_brightness_dim),
                hint = stringResource(
                    when {
                        state.nightAdjusted -> R.string.player_night_hint
                        dimmed -> R.string.player_picture_brightness_hint_reset
                        else -> R.string.player_picture_brightness_hint
                    },
                ),
                value = stringResource(R.string.player_percent_value, percent),
                onAdjust = { direction, _ -> onBrightnessChange(PictureBrightness.stepped(current, direction)) },
                onReset = { onBrightnessChange(PictureBrightness.DEFAULT_PERCENT) },
            )
        }
        item(key = "decoding-title") { SectionTitle(stringResource(R.string.player_video_decoding)) }
        items(VideoDecoding.entries, key = { it }) { decoding ->
            TrackListItem(
                headline = stringResource(decoding.label()),
                supporting = stringResource(state.decodingDetail(decoding)),
                selected = decoding == state.selectedDecoding,
                onClick = { onSelectDecoding(decoding) },
                enabled = state.canSelect(decoding),
            )
        }
        item(key = "note") {
            Text(
                text = stringResource(R.string.player_picture_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

internal fun PictureSize.label(): Int = when (this) {
    PictureSize.ORIGINAL -> R.string.player_picture_size_original
    PictureSize.TRIM -> R.string.player_picture_size_trim
    PictureSize.FILL -> R.string.player_picture_size_fill
    PictureSize.ZOOM -> R.string.player_picture_size_zoom
    PictureSize.STRETCH -> R.string.player_picture_size_stretch
}

/** 选了“去掉黑边”时，告诉用户量出来的结果。 */
@Composable
private fun BlackBarState.text(): String {
    val side = (bars.side * 100).roundToInt()
    val vertical = (bars.vertical * 100).roundToInt()
    return when {
        this == BlackBarState.Measuring -> stringResource(R.string.player_black_bars_measuring)
        this == BlackBarState.Unavailable -> stringResource(R.string.player_black_bars_unavailable)
        bars == BlackBars.NONE -> stringResource(R.string.player_black_bars_none)
        side == 0 -> stringResource(R.string.player_black_bars_vertical, vertical)
        vertical == 0 -> stringResource(R.string.player_black_bars_side, side)
        else -> stringResource(R.string.player_black_bars_both, vertical, side)
    }
}

private fun PictureSize.detail(): Int = when (this) {
    PictureSize.ORIGINAL -> R.string.player_picture_size_original_detail
    PictureSize.TRIM -> R.string.player_picture_size_trim_detail
    PictureSize.FILL -> R.string.player_picture_size_fill_detail
    PictureSize.ZOOM -> R.string.player_picture_size_zoom_detail
    PictureSize.STRETCH -> R.string.player_picture_size_stretch_detail
}

private fun VideoDecoding.label(): Int = when (this) {
    VideoDecoding.AUTO -> R.string.player_video_decoding_auto
    VideoDecoding.SOFTWARE -> R.string.player_video_decoding_software
    VideoDecoding.SERVER -> R.string.player_video_decoding_server
}

internal fun PlayerUiState.Ready.canSelect(decoding: VideoDecoding): Boolean = when (decoding) {
    VideoDecoding.AUTO -> true
    VideoDecoding.SOFTWARE -> softwareDecoding != DecodingAbility.UNSUPPORTED
    VideoDecoding.SERVER -> serverDecodes
}

/** 选不了时写原因。以前软解跟不上的，服务器能转码时选了也会交给服务器。 */
internal fun PlayerUiState.Ready.decodingDetail(decoding: VideoDecoding): Int = when (decoding) {
    VideoDecoding.AUTO -> R.string.player_video_decoding_auto_detail
    VideoDecoding.SOFTWARE -> when {
        softwareDecoding == DecodingAbility.UNSUPPORTED -> R.string.player_video_decoding_software_unsupported
        softwareDecoding == DecodingAbility.TOO_SLOW && serverDecodes -> R.string.player_video_decoding_software_slow
        else -> R.string.player_video_decoding_software_detail
    }
    VideoDecoding.SERVER -> when {
        serverDecodes -> R.string.player_video_decoding_server_detail
        transcodeAllowed -> R.string.player_video_decoding_server_no_permission
        else -> R.string.player_quality_unavailable
    }
}
