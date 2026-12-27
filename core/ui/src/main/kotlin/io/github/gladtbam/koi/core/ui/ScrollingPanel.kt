package io.github.gladtbam.koi.core.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import kotlinx.coroutines.launch

private val PanelShape = RoundedCornerShape(12.dp)

/** 只看不选的面板，进来就获得焦点：上下键每次滚三分之一屏，翻页键和频道键滚一屏。 */
@Composable
fun ScrollingPanel(
    modifier: Modifier = Modifier,
    /** 透明时不画底色和圆角，放在侧边面板里用。 */
    background: Color = MaterialTheme.colorScheme.surfaceVariant,
    content: @Composable () -> Unit,
) {
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    // 连按时动画还没走完，下一次在上一次的目标上接着加，不从当前位置算
    var target by remember { mutableIntStateOf(0) }
    // 到点切换主题时页面重新挂上去，焦点会丢
    LaunchedEffect(KoiTheme.style) { focusRequester.tryRequestFocus() }

    Box(
        modifier = modifier
            .clip(PanelShape)
            .background(background)
            .focusRequester(focusRequester)
            .onPreviewKeyEvent { event ->
                val viewport = scrollState.viewportSize
                val delta = when (event.key) {
                    Key.DirectionDown -> viewport / 3
                    Key.DirectionUp -> -viewport / 3
                    Key.PageDown, Key.ChannelDown -> viewport * 9 / 10
                    Key.PageUp, Key.ChannelUp -> -viewport * 9 / 10
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) {
                    val from = if (scrollState.isScrollInProgress) target else scrollState.value
                    target = (from + delta).coerceIn(0, scrollState.maxValue)
                    scope.launch { scrollState.animateScrollTo(target, tween(SCROLL_MS, easing = LinearEasing)) }
                }
                true
            }
            .focusable(),
    ) {
        Box(
            modifier = Modifier
                .verticalScroll(scrollState)
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) { content() }
        ScrollIndicator(
            state = scrollState,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .padding(vertical = 12.dp, horizontal = 6.dp)
                .width(4.dp),
        )
    }
}

private const val SCROLL_MS = 150

/** 右边的滚动位置条，只在原文超过一屏时显示。位置只在绘制时读，滚动时不重组。 */
@Composable
private fun ScrollIndicator(state: ScrollState, modifier: Modifier = Modifier) {
    if (state.maxValue <= 0 || state.maxValue == Int.MAX_VALUE) return
    val color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    Box(
        modifier = modifier.drawBehind {
            val total = (state.maxValue + state.viewportSize).toFloat()
            val thumb = (size.height * state.viewportSize / total).coerceAtLeast(size.width * 4)
            val top = (size.height - thumb) * state.value / state.maxValue
            drawRoundRect(
                color = color,
                topLeft = Offset(0f, top),
                size = Size(size.width, thumb),
                cornerRadius = CornerRadius(size.width / 2),
            )
        },
    )
}
