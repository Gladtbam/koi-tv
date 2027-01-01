package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.loopsAround
import io.github.gladtbam.koi.core.ui.screenWidth

/**
 * 控制栏上的一排按钮：播放控制在左边，字幕、音轨等面板在右边。从下面回来时回到原来那个按钮，[rowFocus] 就是整排。
 * 按下键到下面的第一排 [below]，没有时为 null。
 */
@Composable
internal fun OsdButtonRow(
    state: PlayerUiState.Ready,
    seekSeconds: SeekSeconds,
    playFocus: FocusRequester,
    rowFocus: FocusRequester,
    below: OsdRow?,
    onRowChange: (OsdRow?) -> Unit,
    onTogglePlay: () -> Unit,
    onStop: () -> Unit,
    onSeekBy: (forward: Boolean, stepMillis: Long) -> Unit,
    onPreviousEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onOpenPanel: (SidePanel) -> Unit,
    onOpenInfo: () -> Unit,
) {
    val item = state.item
    val simple = LocalInterfaceEffects.current.simple
    val canGoPrevious = item.canGoPrevious || state.queuedPrevious
    val canGoNext = item.canGoNext || state.queuedNext
    val buttonCount =
        (if (simple) SIMPLE_FIXED_BUTTONS else OSD_FIXED_BUTTONS) + (if (canGoPrevious) 1 else 0) +
            (if (canGoNext) 1 else 0) +
            (if (state.qualityOptions.size > 1) 1 else 0) + (if (state.chapters.isNotEmpty()) 1 else 0)
    val buttonScale = osdButtonScale(screenWidth() - KoiDimens.SafeAreaHorizontal * 2, buttonCount)
    // 按钮名字不占高度，按钮按中线对齐，大小不同也在一条线上
    CompositionLocalProvider(LocalOsdButtonScale provides buttonScale) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // 从下面回来时回到原来那个按钮；focusRestorer 要配 focusGroup 才生效
                .focusRequester(rowFocus)
                .loopsAround()
                .focusRestorer(playFocus)
                .focusGroup()
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown &&
                        below != null
                    ) {
                        onRowChange(below)
                        true
                    } else {
                        false
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BUTTON_GAP * buttonScale),
        ) {
            if (canGoPrevious) {
                val label = when {
                    (item.part?.number ?: 1) > 1 -> R.string.player_previous_part
                    state.queuedPrevious -> R.string.player_previous_item
                    else -> R.string.player_previous_episode
                }
                OsdButton(KoiIcons.SkipPrevious, stringResource(label), onPreviousEpisode)
            }
            TransportButtons(
                state.wantsToPlay,
                seekSeconds,
                playFocus,
                onSeekBy,
                onTogglePlay,
                onStop.takeUnless { simple },
            )
            if (canGoNext) {
                val label = when {
                    item.part?.let { it.number < it.count } == true -> R.string.player_next_part
                    state.queuedNext -> R.string.player_next_item
                    else -> R.string.player_next_episode
                }
                OsdButton(KoiIcons.SkipNext, stringResource(label), onNextEpisode)
            }
            if (!simple) {
                Spacer(modifier = Modifier.weight(1f))
                PanelButtons(
                    state,
                    onOpenPanel,
                    onOpenInfo,
                    onOpenChapters = { onRowChange(OsdRow.CHAPTERS) },
                )
            }
        }
    }
}

/** 一直都有的按钮：后退、播放暂停、停止、前进，字幕、音轨、画面比例、速度、睡眠定时、跳到指定时间、播放信息、更多。 */
private const val OSD_FIXED_BUTTONS = 12

/** 简洁界面里一直都有的：后退、播放暂停、前进。 */
private const val SIMPLE_FIXED_BUTTONS = 3
