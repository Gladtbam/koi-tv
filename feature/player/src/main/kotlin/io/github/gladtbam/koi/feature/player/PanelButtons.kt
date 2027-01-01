package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.model.ControlBarLayout
import io.github.gladtbam.koi.core.model.ControlButton
import io.github.gladtbam.koi.core.ui.controlButtonText

/** 控制栏右边的按钮：打开字幕、音轨等面板，按用户排的顺序，最后是“更多”。简洁界面没有。 */
@Composable
internal fun PanelButtons(buttons: List<ControlButton>, onOpen: (ControlButton) -> Unit, onOpenMore: () -> Unit) {
    for (button in buttons) {
        key(button) {
            val label = stringResource(controlButtonText(button))
            val icon = button.icon
            if (icon != null) {
                OsdButton(icon, label, { onOpen(button) })
            } else {
                OsdButton(
                    label = label,
                    onClick = { onOpen(button) },
                    // 数字比图标更看得出是输入时间
                    content = { iconSize, _ -> IconNumber(JUMP_ICON_TEXT, fontSize = iconSize * JUMP_TEXT_SCALE) },
                )
            }
        }
    }
    OsdButton(KoiIcons.MoreHoriz, stringResource(R.string.player_more), onOpenMore)
}

/** 现在有哪些按钮：没有别的画质可选时没有“画质”，没有章节时没有“章节”。[onBar] 为 false 时是收进“更多”的。 */
internal fun ControlBarLayout.available(state: PlayerUiState.Ready, onBar: Boolean): List<ControlButton> =
    buttons.filter { button ->
        isOnBar(button) == onBar && when (button) {
            ControlButton.QUALITY -> state.qualityOptions.size > 1
            ControlButton.CHAPTERS -> state.chapters.isNotEmpty()
            else -> true
        }
    }

/** 打开 [button] 的面板、播放信息，或者控制栏下面的章节。 */
internal fun PlayerOverlays.open(button: ControlButton) = when (button) {
    ControlButton.SUBTITLES -> openPanel(SidePanel.Subtitles)
    ControlButton.AUDIO -> openPanel(SidePanel.Audio)
    ControlButton.QUALITY -> openPanel(SidePanel.Quality)
    ControlButton.PICTURE -> openPanel(SidePanel.Picture)
    ControlButton.SPEED -> openPanel(SidePanel.Speed)
    ControlButton.SLEEP_TIMER -> openPanel(SidePanel.SleepTimer)
    ControlButton.JUMP_TO_TIME -> openPanel(SidePanel.JumpToTime)
    ControlButton.CHAPTERS -> openRow(OsdRow.CHAPTERS)
    ControlButton.INFO -> openInfo()
}

/** 为 null 的用文字，见 [PanelButtons]。 */
private val ControlButton.icon: KoiIcons?
    get() = when (this) {
        ControlButton.SUBTITLES -> KoiIcons.Subtitles
        ControlButton.AUDIO -> KoiIcons.VolumeUp
        ControlButton.QUALITY -> KoiIcons.HighQuality
        ControlButton.PICTURE -> KoiIcons.AspectRatio
        ControlButton.SPEED -> KoiIcons.Speed
        ControlButton.SLEEP_TIMER -> KoiIcons.Bedtime
        ControlButton.JUMP_TO_TIME -> null
        ControlButton.CHAPTERS -> KoiIcons.Toc
        ControlButton.INFO -> KoiIcons.Info
    }

/** “跳到指定时间”按钮上的字。 */
private const val JUMP_ICON_TEXT = "0:00"
private const val JUMP_TEXT_SCALE = 0.58f
