package io.github.gladtbam.koi.core.icons

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor

/**
 * Koi 用到的 Material Symbols 图标，每个都有描边和填充两版：
 * 平时用描边版，获得焦点或选中时换填充版（直接换图，不做动画）。来源见模块里的 ICONS.md。
 */
enum class KoiIcons(@param:DrawableRes val outlined: Int, @param:DrawableRes val filled: Int) {
    Search(R.drawable.ic_search, R.drawable.ic_search_filled),
    Home(R.drawable.ic_home, R.drawable.ic_home_filled),

    /** 原图标的描边和填充两版相同。 */
    History(R.drawable.ic_history, R.drawable.ic_history),
    Movie(R.drawable.ic_movie, R.drawable.ic_movie_filled),
    Tv(R.drawable.ic_tv, R.drawable.ic_tv_filled),
    VideoLibrary(R.drawable.ic_video_library, R.drawable.ic_video_library_filled),
    Folder(R.drawable.ic_folder, R.drawable.ic_folder_filled),
    Group(R.drawable.ic_group, R.drawable.ic_group_filled),
    Settings(R.drawable.ic_settings, R.drawable.ic_settings_filled),
    Mic(R.drawable.ic_mic, R.drawable.ic_mic_filled),
    PlayArrow(R.drawable.ic_play_arrow, R.drawable.ic_play_arrow_filled),
    Pause(R.drawable.ic_pause, R.drawable.ic_pause_filled),
    Stop(R.drawable.ic_stop, R.drawable.ic_stop_filled),
    Lock(R.drawable.ic_lock, R.drawable.ic_lock_filled),
    AspectRatio(R.drawable.ic_aspect_ratio, R.drawable.ic_aspect_ratio_filled),
    Speed(R.drawable.ic_speed, R.drawable.ic_speed_filled),
    Bedtime(R.drawable.ic_bedtime, R.drawable.ic_bedtime_filled),
    SkipPrevious(R.drawable.ic_skip_previous, R.drawable.ic_skip_previous_filled),
    SkipNext(R.drawable.ic_skip_next, R.drawable.ic_skip_next_filled),

    /** 后退、前进的箭头，中间空着，秒数由界面写上去。原图标的描边和填充两版相同。 */
    SeekBack(R.drawable.ic_seek_back, R.drawable.ic_seek_back),
    SeekForward(R.drawable.ic_seek_forward, R.drawable.ic_seek_forward),
    Subtitles(R.drawable.ic_subtitles, R.drawable.ic_subtitles_filled),
    VolumeUp(R.drawable.ic_volume_up, R.drawable.ic_volume_up_filled),
    HighQuality(R.drawable.ic_high_quality, R.drawable.ic_high_quality_filled),
    Toc(R.drawable.ic_toc, R.drawable.ic_toc_filled),
    Info(R.drawable.ic_info, R.drawable.ic_info_filled),

    /** 三个点。原图标的描边和填充两版相同。 */
    MoreHoriz(R.drawable.ic_more_horiz, R.drawable.ic_more_horiz),
}

/**
 * 显示一个图标。只有图标、没有文字的按钮必须给 [contentDescription]；旁边已有文字说明时传 null。
 */
@Composable
fun KoiIcon(
    icon: KoiIcons,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    tint: Color = LocalContentColor.current,
) {
    Icon(
        painter = painterResource(if (filled) icon.filled else icon.outlined),
        contentDescription = contentDescription,
        modifier = modifier,
        tint = tint,
    )
}
