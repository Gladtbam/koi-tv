package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.tv.material3.MaterialTheme
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.ui.spokenTime
import kotlinx.coroutines.delay

/** 拖动停下多久后读屏念位置，比真正跳过去的时间短。 */
private const val SPOKEN_SCRUB_DELAY_MS = 300L

/**
 * 进度条。获得焦点时变粗并显示圆点，左右键拖动，确认键立即跳转。
 * 鼠标或手指可以点、可以拖，松开时才跳过去。
 * 章节的分界画成进度条上的缺口，可以跳过的片段画在进度条下面。
 */
@Composable
internal fun SeekBar(
    player: Player,
    scrubber: Scrubber,
    isPlaying: Boolean,
    positionMillis: Long,
    bufferedMillis: Long,
    durationMillis: Long?,
    chapters: List<Chapter>,
    segments: List<MediaSegment>,
    focusRequester: FocusRequester,
    downTarget: FocusRequester,
    onScrub: (forward: Boolean, repeatCount: Int) -> Unit,
    onCenter: () -> Unit,
) {
    val scrubTarget = scrubber.target
    var focused by remember { mutableStateOf(false) }
    // 读屏在获得焦点、拖动、播放或暂停时念一次位置；跟着播放一直变的话会念个不停
    var spokenPosition by remember { mutableLongStateOf(player.currentPosition) }
    LaunchedEffect(focused, scrubTarget, isPlaying) {
        // 按住不放时等停下来再念
        if (scrubTarget != null) delay(SPOKEN_SCRUB_DELAY_MS)
        spokenPosition = scrubTarget ?: player.currentPosition
    }
    val description = stringResource(R.string.player_seek_bar)
    val spokenState = if (durationMillis == null) {
        spokenTime(spokenPosition)
    } else {
        stringResource(R.string.player_seek_bar_position, spokenTime(spokenPosition), spokenTime(durationMillis))
    }
    val colors = KoiTheme.colors
    val thumbColor = MaterialTheme.colorScheme.onSurface
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            .semantics {
                contentDescription = description
                stateDescription = spokenState
            }
            .focusRequester(focusRequester)
            .focusProperties { down = downTarget }
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> onScrub(false, event.nativeKeyEvent.repeatCount)
                    Key.DirectionRight -> onScrub(true, event.nativeKeyEvent.repeatCount)
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter ->
                        if (event.nativeKeyEvent.repeatCount == 0) onCenter()
                    else -> return@onKeyEvent false
                }
                true
            }
            .focusable()
            .seekBarPointer(scrubber, durationMillis),
    ) {
        val barHeight = (if (focused) 8.dp else 4.dp).toPx()
        val top = (size.height - barHeight) / 2
        val radius = CornerRadius(barHeight / 2)
        fun xOf(millis: Long): Float =
            if (durationMillis == null) 0f else size.width * (millis.toFloat() / durationMillis).coerceIn(0f, 1f)

        drawRoundRect(colors.progressTrack, Offset(0f, top), Size(size.width, barHeight), radius)
        drawRoundRect(colors.progressBuffered, Offset(0f, top), Size(xOf(bufferedMillis), barHeight), radius)
        drawRoundRect(colors.progressPlayed, Offset(0f, top), Size(xOf(positionMillis), barHeight), radius)
        if (durationMillis != null) {
            val gap = 2.dp.toPx()
            chapters.forEach { chapter ->
                if (chapter.startMillis > 0) {
                    drawRect(
                        colors.videoBackground,
                        Offset(xOf(chapter.startMillis) - gap / 2, top),
                        Size(gap, barHeight),
                    )
                }
            }
            val markHeight = 3.dp.toPx()
            val markTop = top + barHeight + 2.dp.toPx()
            segments.forEach { segment ->
                val start = xOf(segment.startMillis)
                drawRect(colors.segmentMarker, Offset(start, markTop), Size(xOf(segment.endMillis) - start, markHeight))
            }
        }
        if (focused) {
            drawCircle(thumbColor, radius = 9.dp.toPx(), center = Offset(xOf(positionMillis), size.height / 2))
        }
    }
}

/** 鼠标或手指点到、拖到哪里，进度就到哪里；松开时跳过去，被打断时不跳。 */
private fun Modifier.seekBarPointer(scrubber: Scrubber, durationMillis: Long?): Modifier {
    if (durationMillis == null) return this
    return pointerInput(scrubber, durationMillis) {
        awaitEachGesture {
            val down = awaitFirstDown()
            fun moveTo(change: PointerInputChange) {
                change.consume()
                scrubber.moveTo(SeekSteps.positionAt(change.position.x, size.width, durationMillis))
            }
            try {
                moveTo(down)
                if (drag(down.id, ::moveTo)) scrubber.commit()
            } finally {
                // 被打断的，包括拖着时进度条没了；跳过去了的不受影响
                scrubber.cancel()
            }
        }
    }
}
