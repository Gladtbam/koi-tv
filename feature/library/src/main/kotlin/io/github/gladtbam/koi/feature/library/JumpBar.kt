package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.PointerFocus
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import kotlin.math.roundToInt

/** 跳转栏的宽度，放在网格右边的安全边距里，不挤掉一列卡片。四位数的年份要宽一些。 */
internal val JumpBarWidth = 28.dp
internal val YearBarWidth = 36.dp

/** 一格最高这么高；字母多、屏幕放不下时按高度均分。 */
private val JumpSlotMaxHeight = 28.dp

/** 年份再多，一格也不矮于这么高，放不下的上下滚动。 */
private val YearSlotMinHeight = 22.dp

/**
 * 网格右边的跳转栏，按名称排序时列出有内容的字母，按年份排序（[years]）时列出年份。焦点所在的卡片属于哪个，哪个就高亮；
 * 从网格往右移进来时，焦点落在它上面。按确认键跳到这个字母开头的、这一年的第一项。
 */
@Composable
internal fun JumpBar(
    index: JumpIndex,
    current: String?,
    onJump: (JumpTarget) -> Unit,
    modifier: Modifier = Modifier,
    years: Boolean = false,
) {
    val labels = index.targets.keys.toList()
    val requesters = remember(labels) { labels.associateWith { FocusRequester() } }
    val density = LocalDensity.current
    val width = if (years) YearBarWidth else JumpBarWidth
    BoxWithConstraints(modifier = modifier.width(width)) {
        // 按整像素均分：每格四舍五入后加起来可能比栏高，最后一格会被压扁
        val shared = minOf(with(density) { (constraints.maxHeight / labels.size).toDp() }, JumpSlotMaxHeight)
        val slotHeight = if (years) maxOf(shared, YearSlotMinHeight) else shared
        val scroll = rememberScrollState()
        var focused by remember { mutableStateOf(false) }
        // 放不下时，焦点在网格里走到哪一年，那一年就露在中间
        LaunchedEffect(current, labels, focused) {
            val position = labels.indexOf(current).takeIf { it >= 0 && !focused } ?: return@LaunchedEffect
            val slot = with(density) { slotHeight.toPx() }
            scroll.animateScrollTo(
                (slot * (position + 0.5f) - constraints.maxHeight / 2f).roundToInt().coerceAtLeast(0),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .onFocusChanged { focused = it.hasFocus }
                .focusProperties {
                    // 不管从网格的哪一行移进来，都落在当前的字母上，上下各按几下就能跳到相邻的字母
                    onEnter = { if (!PointerFocus.isMoving) current?.let(requesters::get)?.tryRequestFocus() }
                }
                .focusGroup()
                .then(if (slotHeight > shared) Modifier.verticalScroll(scroll) else Modifier),
            verticalArrangement = Arrangement.Center,
        ) {
            for (label in labels) {
                JumpSlot(
                    label = label,
                    current = label == current,
                    width = width,
                    height = slotHeight,
                    onClick = { index.targets[label]?.let(onJump) },
                    modifier = Modifier.focusRequester(requesters.getValue(label)),
                )
            }
        }
    }
}

/**
 * 跳转栏的一格。字母多时一格只有 15dp 左右，比字的行高还矮；不用会裁剪内容的 Surface，
 * 字按自己的高度居中画，超出格子也不会被裁掉。获得焦点时和其他按钮一样反色、放大。
 */
@Composable
private fun JumpSlot(
    label: String,
    current: Boolean,
    width: Dp,
    height: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .size(width = width, height = height)
            .onFocusChanged { focused = it.isFocused }
            .graphicsLayer {
                val scale = if (focused) FocusedScale else 1f
                scaleX = scale
                scaleY = scale
            }
            .then(if (focused) Modifier.background(colors.inverseSurface, RoundedCornerShape(50)) else Modifier)
            .clickable(interactionSource = null, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            maxLines = 1,
            softWrap = false,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (current || focused) FontWeight.Bold else FontWeight.Normal,
            color = when {
                focused -> colors.inverseOnSurface
                current -> colors.primary
                else -> colors.onSurfaceVariant
            },
            modifier = Modifier.wrapContentHeight(unbounded = true),
        )
    }
}

private const val FocusedScale = 1.25f
