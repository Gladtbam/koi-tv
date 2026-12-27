package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/** 上下拖这么远换一排。 */
private val ROW_DRAG_DISTANCE = 40.dp

/** 在控制栏上滚滚轮，或者手指上下滑：在按钮和下方的几排（章节、本季剧集）之间换，和上下键一样。 */
@Composable
internal fun Modifier.osdRowsPointer(rows: List<OsdRow>, row: OsdRow?, onRowChange: (OsdRow?) -> Unit): Modifier {
    val move by rememberUpdatedState { down: Boolean ->
        val target = nextOsdRow(rows, row, down)
        if (target != row) onRowChange(target)
    }
    return this
        .pointerInput(Unit) {
            var distance = 0f
            detectVerticalDragGestures(onDragStart = { distance = 0f }) { change, amount ->
                change.consume()
                val before = distance
                distance += amount
                val threshold = ROW_DRAG_DISTANCE.toPx()
                // 一次滑动只换一排。手指往上滑，露出下面的
                if (before > -threshold && distance <= -threshold) move(true)
                if (before < threshold && distance >= threshold) move(false)
            }
        }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type != PointerEventType.Scroll) continue
                    val amount = event.changes.sumOf { it.scrollDelta.y.toDouble() }
                    if (amount != 0.0) move(amount > 0)
                }
            }
        }
}

/** 从 [row]（null 是按钮那一排）往下或往上一排；到头了还是原来那排。 */
internal fun nextOsdRow(rows: List<OsdRow>, row: OsdRow?, down: Boolean): OsdRow? {
    val index = rows.indexOf(row)
    return if (down) rows.getOrNull(index + 1) ?: row else rows.getOrNull(index - 1)
}
