package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.MaterialTheme

private val STRONG_WIDTH = 6.dp

/**
 * 焦点在圆角 [radius] 的卡片上时的边框。按钮和列表项获得焦点时整个反色，本来就看得清；卡片上是图片，只有这一圈。
 * 设置里打开了“焦点更醒目”时更粗，用主题的强调色，整个画在卡片外面：不然会盖住底边的观看进度条，颜色也和它一样。
 */
@Composable
@ReadOnlyComposable
fun cardFocusBorder(radius: Dp): Border = if (LocalInterfaceEffects.current.strongFocus) {
    val outside = STRONG_WIDTH / 2
    Border(
        BorderStroke(STRONG_WIDTH, MaterialTheme.colorScheme.primary),
        inset = outside,
        shape = RoundedCornerShape(radius + outside),
    )
} else {
    Border(BorderStroke(3.dp, MaterialTheme.colorScheme.onSurface), shape = RoundedCornerShape(radius))
}

/** 用在卡片下面的第一行文字上：醒目的边框画在卡片外面，要多留点地方，不然会压住文字。 */
@Composable
@ReadOnlyComposable
fun Modifier.belowCardBorder(): Modifier = if (LocalInterfaceEffects.current.strongFocus) padding(top = 5.dp) else this
