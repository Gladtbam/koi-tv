package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.tv.material3.MaterialTheme
import io.github.gladtbam.koi.core.designsystem.theme.OnVideoTextShadow
import io.github.gladtbam.koi.core.designsystem.theme.withShadow

/**
 * 播放页侧边面板（字幕、音轨、画质、章节、播放信息）的主题：所有文字都带 [OnVideoTextShadow]。
 *
 * 面板是半透明的，画面很亮时浅色字靠阴影托住，不用把面板加深。面板里的列表项和按钮
 * 获得焦点时变成浅底深字，它们的文字用 `withoutShadowOnDarkContent()` 去掉阴影。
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
