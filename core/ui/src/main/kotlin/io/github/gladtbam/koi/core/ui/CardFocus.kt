package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.MaterialTheme

/**
 * 焦点在卡片上时的边框。按钮和列表项获得焦点时整个反色，本来就看得清；卡片上是图片，只有这一圈。
 * 设置里打开了“焦点更醒目”时更粗，用主题的强调色。
 */
@Composable
@ReadOnlyComposable
fun cardFocusBorder(shape: Shape): Border {
    val stroke = if (LocalInterfaceEffects.current.strongFocus) {
        BorderStroke(6.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(3.dp, MaterialTheme.colorScheme.onSurface)
    }
    return Border(stroke, shape = shape)
}
