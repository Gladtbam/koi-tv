package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.Card
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Rule
import org.junit.Test

/** 循环滚动：左右走到头再按一下，绕到另一头。 */
class RowLoopTest {

    @get:Rule
    val screen = KoiScreen()

    /** 一行 [count] 张卡片，焦点在第一张。 */
    private fun showRow(count: Int, sideBar: Boolean = false) {
        screen.show {
            val memory = rememberFocusMemory()
            RestoreFocusEffect(memory, Unit)
            CompositionLocalProvider(LocalSideBarOnLeft provides sideBar) {
                Row {
                    if (sideBar) Button(onClick = {}) { Text("侧栏") }
                    FocusRestoringRow { items(count) { Item(memory, it) } }
                }
            }
        }
        screen.assertFocused("第0部")
    }

    @Composable
    private fun Item(memory: FocusMemory, index: Int) = Card(
        onClick = {},
        modifier = Modifier.size(200.dp).restorableFocus(memory, "$index", isDefault = index == 0),
    ) { Text("第${index}部") }

    @Test
    fun 第一项再按左到最后一项_再按右回来() {
        showRow(60)
        screen.press(KEYCODE_DPAD_LEFT)
        screen.assertFocused("第59部")
        screen.press(KEYCODE_DPAD_RIGHT)
        screen.assertFocused("第0部")
        // 绕过去以后照常一项一项走
        screen.press(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_LEFT)
        screen.assertFocused("第58部")
    }

    @Test
    fun 一屏放得下时也循环() {
        showRow(3)
        screen.press(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT)
        screen.assertFocused("第0部")
    }

    @Test
    fun 只有一项时不动() {
        showRow(1)
        screen.press(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_LEFT)
        screen.assertFocused("第0部")
    }

    @Test
    fun 按住不放时到头就停_松开再按才绕过去() {
        showRow(3)
        screen.press(KEYCODE_DPAD_RIGHT)
        screen.hold(KEYCODE_DPAD_RIGHT)
        screen.assertFocused("第2部")
        screen.press(KEYCODE_DPAD_RIGHT)
        screen.assertFocused("第0部")
    }

    @Test
    fun 左边是侧栏时按左去侧栏_右边照样循环() {
        showRow(3, sideBar = true)
        screen.press(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT)
        screen.assertFocused("第0部")
        screen.press(KEYCODE_DPAD_LEFT)
        screen.assertFocused("侧栏")
    }

    @Test
    fun 不能滚动的一排按钮也循环() {
        screen.show {
            Row(Modifier.loopsAround()) {
                repeat(4) { Button(onClick = {}, modifier = Modifier.loopItem()) { Text("按钮$it") } }
            }
        }
        screen.press(KEYCODE_DPAD_RIGHT)
        while (!screen.hasFocus("按钮0")) screen.press(KEYCODE_DPAD_LEFT)
        screen.press(KEYCODE_DPAD_LEFT)
        screen.assertFocused("按钮3")
        screen.press(KEYCODE_DPAD_RIGHT)
        screen.assertFocused("按钮0")
    }
}
