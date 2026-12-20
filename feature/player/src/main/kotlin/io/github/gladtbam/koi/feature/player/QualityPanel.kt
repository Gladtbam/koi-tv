package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.ui.TrackListItem
import io.github.gladtbam.koi.core.ui.streamQualityText
import io.github.gladtbam.koi.core.ui.tryRequestFocus

private val QualityPanelWidth = 420.dp

/**
 * 右侧的画质面板。选了马上从当前位置换流，面板不收起，返回键收起。
 * 服务器拒绝过转码时，限制画质的选项选不了。
 */
@Composable
internal fun QualityPanel(
    state: PlayerUiState.Ready,
    onSelect: (StreamQuality) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        selectedFocus.tryRequestFocus()
    }
    // 设置里的默认画质可能比这个片子的原文件还高，这时等于原画
    val selected = state.quality.takeIf { it in state.qualityOptions } ?: StreamQuality.AUTO
    // 网速不够时自动降了画质：选原画就不再自动调整
    val autoNote = stringResource(if (state.autoQuality) R.string.player_quality_original_note else R.string.player_quality_auto_note)
    val autoChosenNote = state.bandwidth?.takeIf { state.autoQuality }
        ?.let { stringResource(R.string.player_quality_auto_chosen, PlaybackInfoFormat.bitrate(it)) }
    val limitNote = stringResource(R.string.player_quality_limit_note)
    val unavailable = stringResource(R.string.player_quality_unavailable)

    LazyColumn(
        modifier = modifier
            .fillMaxHeight()
            .width(QualityPanelWidth)
            .background(KoiTheme.colors.playerSidePanel),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = KoiDimens.SafeAreaVertical),
    ) {
        item(key = "title") { SectionTitle(stringResource(R.string.player_quality)) }
        items(state.qualityOptions, key = { it.name }) { quality ->
            val auto = quality == StreamQuality.AUTO
            val enabled = auto || state.transcodeAllowed
            TrackListItem(
                headline = streamQualityText(quality),
                supporting = when {
                    !enabled -> unavailable
                    auto -> autoNote
                    quality == selected && autoChosenNote != null -> autoChosenNote
                    else -> limitNote
                },
                selected = quality == selected,
                onClick = { onSelect(quality) },
                enabled = enabled,
                modifier = if (quality == selected) Modifier.focusRequester(selectedFocus) else Modifier,
            )
        }
    }
}
