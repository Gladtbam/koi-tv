package io.github.gladtbam.koi.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Typography

/**
 * 叠在视频画面上的文字（播放控制栏、播放页侧边面板）下面垫的暗影。
 *
 * 那里只有很淡的遮罩或半透明面板，画面很亮时（大片白墙、雪景）浅色字靠这层暗影和画面分开，
 * 不用为此把面板加深、挡住画面。
 */
val OnVideoTextShadow = Shadow(
    color = Color.Black.copy(alpha = 0.9f),
    offset = Offset(0f, 1f),
    blurRadius = 4f,
)

/** 整套字号都加上 [shadow]。 */
fun Typography.withShadow(shadow: Shadow): Typography = copy(
    displayLarge = displayLarge.copy(shadow = shadow),
    displayMedium = displayMedium.copy(shadow = shadow),
    displaySmall = displaySmall.copy(shadow = shadow),
    headlineLarge = headlineLarge.copy(shadow = shadow),
    headlineMedium = headlineMedium.copy(shadow = shadow),
    headlineSmall = headlineSmall.copy(shadow = shadow),
    titleLarge = titleLarge.copy(shadow = shadow),
    titleMedium = titleMedium.copy(shadow = shadow),
    titleSmall = titleSmall.copy(shadow = shadow),
    bodyLarge = bodyLarge.copy(shadow = shadow),
    bodyMedium = bodyMedium.copy(shadow = shadow),
    bodySmall = bodySmall.copy(shadow = shadow),
    labelLarge = labelLarge.copy(shadow = shadow),
    labelMedium = labelMedium.copy(shadow = shadow),
    labelSmall = labelSmall.copy(shadow = shadow),
)

/**
 * 字是深色时去掉阴影：列表项、按钮获得焦点后底色变浅、字变深，暗影只会把字糊开。
 *
 * 在列表项和按钮的内容里用，那里的 [LocalContentColor] 随焦点变化。没有阴影时原样返回。
 */
@Composable
@ReadOnlyComposable
fun TextStyle.withoutShadowOnDarkContent(): TextStyle = // 写成 null 的话，叠在外面带阴影的样式上（ProvideTextStyle）时盖不掉
    if (shadow != null && LocalContentColor.current.isDark()) copy(shadow = Shadow.None) else this

internal fun Color.isDark(): Boolean = luminance() < DARK_CONTENT_LUMINANCE

private const val DARK_CONTENT_LUMINANCE = 0.5f
