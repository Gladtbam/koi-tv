package io.github.gladtbam.koi.core.ui

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalResources

/**
 * 用“·”把几段连起来，比如“2019 · 电影”。英文两边有空格，中文没有，见 `ui_joined_with_dot`。
 * 空列表是空字符串。
 */
fun Resources.joinWithDot(parts: List<String>): String =
    parts.reduceOrNull { joined, part -> getString(R.string.ui_joined_with_dot, joined, part) }.orEmpty()

/** 同 [Resources.joinWithDot]，界面语言变化时跟着变。 */
@Composable
@ReadOnlyComposable
fun joinWithDot(parts: List<String>): String = LocalResources.current.joinWithDot(parts)
