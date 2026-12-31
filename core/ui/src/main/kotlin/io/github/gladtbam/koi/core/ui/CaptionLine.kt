package io.github.gladtbam.koi.core.ui

import android.animation.ValueAnimator
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 卡片下面放不下的字要不要滚动：焦点在卡片上停了一会儿才开始，快速移过去的卡片不用重组。 */
@Stable
internal class CaptionScroll(private val scope: CoroutineScope) {
    var running by mutableStateOf(false)
        private set

    private var waiting: Job? = null

    fun onFocus(focused: Boolean) {
        waiting?.cancel()
        waiting = if (focused) {
            scope.launch {
                delay(SETTLE_MS)
                running = true
            }
        } else {
            null
        }
        if (!focused) running = false
    }

    private companion object {
        const val SETTLE_MS = 1_000L
    }
}

@Composable
internal fun rememberCaptionScroll(): CaptionScroll {
    val scope = rememberCoroutineScope()
    return remember(scope) { CaptionScroll(scope) }
}

/**
 * 卡片下面的一行字，放不下时结尾是省略号。[scroll] 开始后慢慢滚一遍，完了变回原来的样子；在 Koi 或者系统里关掉了动画时不滚动。
 */
@Composable
internal fun CaptionLine(
    text: String,
    scroll: CaptionScroll,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val running =
        scroll.running && LocalInterfaceEffects.current.animations && ValueAnimator.areAnimatorsEnabled()
    var finished by remember(text, running) { mutableStateOf(false) }
    // 滚动时文字按不换行、不省略的全长排版
    var fullWidth by remember(text, running) { mutableIntStateOf(0) }
    val scrolls = running && !finished
    if (scrolls && fullWidth > 0) {
        val density = LocalDensity.current
        LaunchedEffect(fullWidth, density) {
            val distance = with(density) { fullWidth.toDp() } + SCROLL_GAP
            delay((distance / SCROLL_PER_SECOND * 1_000).toLong())
            finished = true
        }
    }
    Text(
        text = text,
        style = style,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (scrolls) fullWidth = it.size.width },
        modifier = modifier.notSpoken().then(if (scrolls) MARQUEE else Modifier),
    )
}

private val SCROLL_PER_SECOND = 40.dp

/** 滚到头以后，隔这么远又是开头。 */
private val SCROLL_GAP = 32.dp

private val MARQUEE = Modifier.basicMarquee(
    iterations = 1,
    initialDelayMillis = 0,
    spacing = MarqueeSpacing(SCROLL_GAP),
    velocity = SCROLL_PER_SECOND,
)
