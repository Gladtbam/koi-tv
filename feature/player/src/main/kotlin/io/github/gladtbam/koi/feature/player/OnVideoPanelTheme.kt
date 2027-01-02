package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.tv.material3.MaterialTheme
import io.github.gladtbam.koi.core.designsystem.theme.OnVideoTextShadow
import io.github.gladtbam.koi.core.designsystem.theme.withShadow

/**
 * 播放页侧边面板（字幕、音轨、画质、章节、播放信息）的主题：所有文字都带 [OnVideoTextShadow]。
 *
 * 面板是半透明的，画面很亮时浅色字靠阴影托住，不用把面板加深。获得焦点的一行变成浅底深字，要去掉阴影：
 * `ActionListItem`、`TrackListItem` 自己会去，别的按钮和自己写样式的文字用 `withoutShadowOnDarkContent()`。
 */
@Composable
internal fun OnVideoPanelTheme(content: @Composable () -> Unit) {
    val typography = MaterialTheme.typography
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme,
        shapes = MaterialTheme.shapes,
        typography = remember(typography) { typography.withShadow(OnVideoTextShadow) },
        content = content,
    )
}
