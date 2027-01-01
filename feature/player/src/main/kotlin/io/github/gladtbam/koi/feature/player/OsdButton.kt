package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.icons.KoiIcon
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.ui.loopItem
import io.github.gladtbam.koi.core.ui.notSpoken
import io.github.gladtbam.koi.core.ui.spokenAs

private val BUTTON_SIZE = 48.dp
internal val PLAY_BUTTON_SIZE = 56.dp
internal val BUTTON_GAP = 12.dp
private const val ICON_SCALE = 0.55f

/** 箭头中间的数字和图标大小的比例，以及往下挪多少。 */
private const val NUMBER_SCALE = 0.36f
private const val NUMBER_OFFSET = 0.04f

/** 按钮排成一行放不下时（界面调大了）一起缩小的比例，见 [osdButtonScale]。 */
internal val LocalOsdButtonScale = compositionLocalOf { 1f }

/** [count] 个按钮和它们之间的间隔排进 [available] 要缩小到几成，放得下时不变。左右两组中间也算一个间隔。 */
internal fun osdButtonScale(available: Dp, count: Int): Float {
    val needed = BUTTON_SIZE * count + (PLAY_BUTTON_SIZE - BUTTON_SIZE) + BUTTON_GAP * count
    return (available / needed).coerceAtMost(1f)
}

/** 只有图标的按钮，获得焦点时换成填充图标。 */
@Composable
internal fun OsdButton(
    icon: KoiIcons,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = BUTTON_SIZE,
    /** 写在图标中间的数，后退和前进的箭头用。 */
    number: Int? = null,
) = OsdButton(label, onClick, modifier, size) { iconSize, focused ->
    KoiIcon(icon = icon, contentDescription = null, filled = focused, modifier = Modifier.size(iconSize))
    if (number != null) {
        // 箭头那个圆的圆心比图标的中心低一点
        IconNumber(
            number.toString(),
            fontSize = iconSize * NUMBER_SCALE,
            modifier = Modifier.offset(y = iconSize * NUMBER_OFFSET),
        )
    }
}

/**
 * 控制栏上的按钮，获得焦点时在下面显示 [label]。名字不占宽度也不占高度，按钮之间的距离和对齐都不受影响。
 * [content] 的参数是图标的大小和有没有焦点。
 */
@Composable
internal fun OsdButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = BUTTON_SIZE,
    content: @Composable (iconSize: Dp, focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaledSize = size * LocalOsdButtonScale.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        IconButton(
            onClick = onClick,
            colors = IconButtonDefaults.colors(
                containerColor = KoiTheme.colors.osdButton,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            modifier = Modifier
                .size(scaledSize)
                .loopItem()
                .spokenAs(label)
                .onFocusChanged { focused = it.isFocused },
        ) {
            content(scaledSize * ICON_SCALE, focused)
        }
        Text(
            text = label,
            style = osdStyle(MaterialTheme.typography.labelMedium),
            maxLines = 1,
            modifier = Modifier
                .notSpoken()
                .zeroSizeBelow()
                .padding(top = 6.dp)
                .alpha(if (focused) 1f else 0f),
        )
    }
}

/** 按钮上当图标用的数字，大小跟着图标走，不受系统字号影响。 */
@Composable
internal fun IconNumber(text: String, fontSize: Dp, modifier: Modifier = Modifier) {
    val scaled = with(LocalDensity.current) { fontSize.toSp() }
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = scaled,
            lineHeight = scaled,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
        ),
        maxLines = 1,
        softWrap = false,
        modifier = modifier.notSpoken(),
    )
}

/** 按内容的实际大小画在自己位置的下方、水平居中，但对外报告大小为 0，不占布局。 */
private fun Modifier.zeroSizeBelow(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(
        constraints
            .copy(minWidth = 0, maxWidth = Constraints.Infinity, minHeight = 0, maxHeight = Constraints.Infinity),
    )
    layout(0, 0) { placeable.place(-placeable.width / 2, 0) }
}
