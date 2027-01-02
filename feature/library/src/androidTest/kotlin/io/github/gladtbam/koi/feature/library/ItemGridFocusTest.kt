package io.github.gladtbam.koi.feature.library

import android.view.KeyEvent
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.data.LibraryLayout
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.ui.HeldScrolling
import io.github.gladtbam.koi.core.ui.ProvideHeldScrolling
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.uitest.KoiScreen
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 上下移动时焦点留在原来那一列，下一行还在屏幕外面、没有排出来时也是。 */
class ItemGridFocusTest {

    @get:Rule
    val screen = KoiScreen()

    private val grid = LazyGridState()
    private val requester = FocusRequester()
    private var focused = 0

    /** 从第几部开始读的，前面的还没有读。 */
    private var first by mutableIntStateOf(0)

    private val held = HeldScrolling { screen.compose.mainClock.currentTime }

    private fun show(cell: Dp) {
        screen.show { ProvideHeldScrolling(held) { Grid(cell) } }
        screen.compose.runOnIdle { requester.requestFocus() }
        screen.press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(first + 2, focused)
    }

    @Composable
    private fun Grid(cell: Dp) = ItemGrid(
        content = LibraryContent.Items(
            (first until 300).map(::item),
            totalCount = 300,
            startIndex = first,
            nextIndex = 300,
        ),
        landscape = false,
        layout = LibraryLayout.entries.first(),
        sort = BrowseSort.NAME,
        endPadding = 48.dp,
        cellMinWidth = cell,
        gridState = grid,
        gridFocus = requester,
        focusMemory = rememberFocusMemory(),
        jumpFocus = null,
        onItemFocused = { focused = it.toInt() },
        actions = LibraryActions.NONE,
    )

    /** 按住 [keyCode] [millis] 毫秒，像系统那样每 50 毫秒重复一次；返回每一帧滚了多少。 */
    private fun hold(keyCode: Int, millis: Long): List<Int> {
        val clock = screen.compose.mainClock
        screen.press(keyCode)
        clock.autoAdvance = false
        val steps = mutableListOf<Int>()
        val began = clock.currentTime
        var repeats = 0
        while (clock.currentTime - began < millis) {
            if (clock.currentTime - began >= repeats * 50L) {
                repeats++
                screen.compose.runOnUiThread {
                    if (!held.onKey(keyCode, down = true, repeats)) {
                        val event = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, keyCode, repeats)
                        screen.compose.activity.window.decorView.dispatchKeyEvent(event)
                    }
                }
            }
            val before = position()
            clock.advanceTimeByFrame()
            screen.compose.runOnIdle { }
            steps += position() - before
        }
        screen.compose.runOnUiThread { held.onKey(keyCode, down = false, repeatCount = 0) }
        clock.autoAdvance = true
        screen.compose.waitForIdle()
        return steps
    }

    private fun position(): Int {
        val rowHeight = grid.layoutInfo.visibleItemsInfo.first().size.height + grid.layoutInfo.mainAxisItemSpacing
        return grid.firstVisibleItemIndex / grid.layoutInfo.maxSpan * rowHeight + grid.firstVisibleItemScrollOffset
    }

    @Test
    fun 按住时匀速滚动_不换列() {
        show(112.dp)
        val columns = grid.layoutInfo.maxSpan
        for (keyCode in listOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP)) {
            val steps = hold(keyCode, millis = 4_000).drop(30)
            assertEquals("第 $focused 项，一行 $columns 项", 2, focused % columns)
            val average = steps.average()
            // 滚回了最上面的不算
            val even = steps.takeWhile { it != 0 }
            assertTrue("不匀：$steps", even.size > 120 && even.all { it / average in 0.75..1.25 })
        }
    }

    private fun item(index: Int) = MediaItem(id = "$index", name = "第 $index 部", type = MediaType.MOVIE)

    /** 不等画面停下来，连着按 [times] 下 [keyCode]。 */
    private fun quickly(keyCode: Int, times: Int) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        repeat(times) { instrumentation.sendKeyDownUpSync(keyCode) }
        screen.compose.waitForIdle()
    }

    private fun check(cell: Dp) {
        show(cell)
        val columns = grid.layoutInfo.maxSpan
        repeat(4) { screen.press(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals("一下一下往下", 2 + 4 * columns, focused)
        repeat(4) { screen.press(KeyEvent.KEYCODE_DPAD_UP) }
        assertEquals("一下一下往上", 2, focused)
        quickly(KeyEvent.KEYCODE_DPAD_DOWN, 12)
        assertEquals("连着往下", 2 + 12 * columns, focused)
        quickly(KeyEvent.KEYCODE_DPAD_UP, 12)
        assertEquals("连着往上", 2, focused)
    }

    @Test
    fun 滚到下一行时前面又读到一页_焦点还是到那一行() {
        first = 180
        show(240.dp)
        val columns = grid.layoutInfo.maxSpan
        val clock = screen.compose.mainClock
        clock.autoAdvance = false
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        repeat(2) { instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN) }
        repeat(4) { clock.advanceTimeByFrame() }
        assertTrue("还没开始滚", grid.isScrollInProgress)
        screen.compose.runOnUiThread { first = 0 }
        clock.autoAdvance = true
        screen.compose.waitForIdle()
        assertEquals(182 + 2 * columns, focused)
        val shown = grid.layoutInfo.visibleItemsInfo.map { it.key }
        assertTrue("$focused 不在屏幕上：$shown", "$focused" in shown)
        // 焦点真的在它上面，接着按还会往下走
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(182 + 3 * columns, focused)
    }

    @Test
    fun 滚到一半用鼠标拖了一下_再按从焦点那里算() {
        show(240.dp)
        val columns = grid.layoutInfo.maxSpan
        val clock = screen.compose.mainClock
        clock.autoAdvance = false
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        repeat(2) { instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN) }
        repeat(2) { clock.advanceTimeByFrame() }
        assertTrue("还没开始滚", grid.isScrollInProgress)
        val dragging = MainScope()
        screen.compose.runOnUiThread { dragging.launch { grid.scroll(MutatePriority.UserInput) { scrollBy(-1f) } } }
        clock.autoAdvance = true
        screen.compose.waitForIdle()
        val stopped = focused
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(stopped + columns, focused)
        dragging.cancel()
    }

    @Test
    fun 中等海报() = check(112.dp)

    @Test
    fun 大海报() = check(140.dp)

    @Test
    fun 一屏只排得下一行() = check(240.dp)
}
