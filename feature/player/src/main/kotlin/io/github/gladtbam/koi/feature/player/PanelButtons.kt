package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.icons.KoiIcons

/** 控制栏右边的按钮：打开字幕、音轨等面板。简洁界面没有。 */
@Composable
internal fun PanelButtons(
    state: PlayerUiState.Ready,
    onOpenPanel: (SidePanel) -> Unit,
    onOpenInfo: () -> Unit,
    onOpenChapters: () -> Unit,
) {
    OsdButton(
        KoiIcons.Subtitles,
        stringResource(R.string.player_subtitles),
        { onOpenPanel(SidePanel.Subtitles) },
    )
    OsdButton(
        KoiIcons.VolumeUp,
        stringResource(R.string.player_audio),
        { onOpenPanel(SidePanel.Audio) },
    )
    if (state.qualityOptions.size > 1) {
        OsdButton(
            KoiIcons.HighQuality,
            stringResource(R.string.player_quality),
            { onOpenPanel(SidePanel.Quality) },
        )
    }
    OsdButton(
        KoiIcons.AspectRatio,
        stringResource(R.string.player_picture),
        { onOpenPanel(SidePanel.Picture) },
    )
    OsdButton(
        KoiIcons.Speed,
        stringResource(R.string.player_speed),
        { onOpenPanel(SidePanel.Speed) },
    )
    OsdButton(
        KoiIcons.Bedtime,
        stringResource(R.string.player_sleep_timer),
        { onOpenPanel(SidePanel.SleepTimer) },
    )
    OsdButton(
        label = stringResource(R.string.player_jump_to_time),
        onClick = { onOpenPanel(SidePanel.JumpToTime) },
        // 数字比图标更看得出是输入时间
        content = { iconSize, _ ->
            IconNumber(JUMP_ICON_TEXT, fontSize = iconSize * JUMP_TEXT_SCALE)
        },
    )
    if (state.chapters.isNotEmpty()) {
        OsdButton(
            KoiIcons.Toc,
            stringResource(R.string.player_chapters),
            onOpenChapters,
        )
    }
    OsdButton(KoiIcons.Info, stringResource(R.string.player_info), onOpenInfo)
    OsdButton(
        KoiIcons.MoreHoriz,
        stringResource(R.string.player_more),
        { onOpenPanel(SidePanel.More) },
    )
}

/** “跳到指定时间”按钮上的字。 */
private const val JUMP_ICON_TEXT = "0:00"
private const val JUMP_TEXT_SCALE = 0.58f
