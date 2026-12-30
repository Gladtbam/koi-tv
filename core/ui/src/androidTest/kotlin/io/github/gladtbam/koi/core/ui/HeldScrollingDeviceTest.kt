package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 按住方向键时，用测试的时钟一帧一帧地走，量列表每一帧滚了多少。 */
class HeldScrollingDeviceTest {

    @get:Rule
    val screen = KoiScreen()

    private val list = LazyListState()
    private val focused = mutableIntStateOf(0)
    private lateinit var focus: FocusManager

    @Test
    fun 按住时匀速滚动_焦点一直看得见() {
        val clock = screen.compose.mainClock
        val held = HeldScrolling { clock.currentTime }
        screen.show {
            focus = LocalFocusManager.current
            ProvideHeldScrolling(held) {
                LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(300) { index ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .onFocusChanged { if (it.isFocused) focused.intValue = index }
                                .border(1.dp, Color.Red)
                                .focusable(),
                        )
                    }
                }
            }
        }
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN)
        clock.autoAdvance = false
        val steps = mutableListOf<Int>()
        var hidden = 0
        val began = clock.currentTime
        var repeats = 0
        // 按住 4 秒：每 50 毫秒重复一次
        while (clock.currentTime - began < 4_000) {
            if (clock.currentTime - began >= repeats * 50L) {
                repeats++
                screen.compose.runOnUiThread {
                    if (!held.onKey(KeyEvent.KEYCODE_DPAD_DOWN, down = true, repeats)) {
                        focus.moveFocus(
                            FocusDirection.Down,
                        )
                    }
                }
            }
            val before = position()
            clock.advanceTimeByFrame()
            screen.compose.runOnIdle { }
            steps += position() - before
            if (list.layoutInfo.visibleItemsInfo.none { it.index == focused.intValue }) hidden++
        }
        // 去掉开头加速的半秒
        val steady = steps.drop(30)
        val average = steady.average()
        assertTrue("每帧平均 $average 像素", average > 20)
        assertTrue("不匀：$steady", steady.all { it > average * 0.8 && it < average * 1.2 })
        assertTrue("有 $hidden 帧看不到焦点", hidden < steps.size / 4)
    }

    /** 滚过的距离，每一项一样高。 */
    private fun position(): Int {
        val item = list.layoutInfo.visibleItemsInfo.first()
        return list.firstVisibleItemIndex * (item.size + list.layoutInfo.mainAxisItemSpacing) +
            list.firstVisibleItemScrollOffset
    }
}
