package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.ui.MediaNumbers
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.streamQualityText

/** 右侧的画质面板，选了从当前位置换流。服务器拒绝过转码时，限制画质的选项选不了。 */
@Composable
internal fun QualityPanel(
    state: PlayerUiState.Ready,
    onSelect: (StreamQuality) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 设置里的默认画质可能比这个片子的原文件还高，这时等于原画
    val selected = state.quality.takeIf { it in state.qualityOptions } ?: StreamQuality.AUTO
    // 网速不够时自动降了画质：选原画就不再自动调整
    val autoNote =
        stringResource(
            if (state.autoQuality) R.string.player_quality_original_note else R.string.player_quality_auto_note,
        )
    val autoChosenNote = state.bandwidth?.takeIf { state.autoQuality }
        ?.let { stringResource(R.string.player_quality_auto_chosen, MediaNumbers.bitrate(it)) }
    fun isEnabled(quality: StreamQuality) = quality == StreamQuality.AUTO || state.transcodeAllowed

    SingleChoicePanel(
        title = stringResource(UiR.string.ui_control_quality),
        options = state.qualityOptions,
        selected = selected,
        onSelect = onSelect,
        headline = { streamQualityText(it) },
        modifier = modifier,
        supporting = { quality ->
            when {
                !isEnabled(quality) -> stringResource(R.string.player_quality_unavailable)
                quality == StreamQuality.AUTO -> autoNote
                quality == selected && autoChosenNote != null -> autoChosenNote
                else -> stringResource(R.string.player_quality_limit_note)
            }
        },
        isEnabled = ::isEnabled,
    )
}
