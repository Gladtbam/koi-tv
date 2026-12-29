package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.blocksPointer
import io.github.gladtbam.koi.core.designsystem.pointerTap
import io.github.gladtbam.koi.core.uitest.KoiScreen
import io.github.gladtbam.koi.core.uitest.Pointer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 用手指和鼠标：点中哪个、执行什么、点完焦点在哪。 */
class PointerTest {

    @get:Rule
    val screen = KoiScreen()

    private val done = mutableListOf<String>()

    @Test
    fun 点一下只执行点中的_焦点跟过去() {
        screen.show {
            Column {
                Item("甲")
                Item("乙")
                Item("丙")
            }
        }
        screen.tap("乙")
        assertEquals(listOf("乙"), done)
        // 遥控器从点的地方接着用
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        screen.assertFocused("丙")
        screen.tap("甲", Pointer.MOUSE)
        assertEquals(listOf("乙", "甲"), done)
    }

    @Test
    fun 按住算长按_不再算点() {
        screen.show {
            Column {
                Item("甲")
                Item("乙")
            }
        }
        screen.longPress("乙")
        assertEquals(listOf("长按乙"), done)
    }

    @Test
    fun 停用的点了没有反应() {
        screen.show {
            Column {
                Item("甲")
                Item("乙", enabled = false)
            }
        }
        screen.tap("乙")
        screen.longPress("乙")
        assertEquals(emptyList<String>(), done)
    }

    /** 从中间开始拖：拖过了头，列表回弹时测试库会一直等下去。 */
    @Test
    fun 手指和鼠标拖动都是滚动列表_不算点() {
        lateinit var list: LazyListState
        screen.show {
            list = rememberLazyListState(initialFirstVisibleItemIndex = 100)
            LazyColumn(Modifier.fillMaxSize(), list) { items(200) { Item("第${it}项") } }
        }
        val low = Offset(400f, 700f)
        val high = Offset(400f, 300f)
        screen.drag(low, high)
        val scrolled = list.firstVisibleItemIndex
        assertTrue("手指拖完在第 $scrolled 项", scrolled > 100)
        // 空中飞鼠大多没有滚轮，按住左键也能拖
        screen.drag(high, low, Pointer.MOUSE)
        assertTrue("鼠标拖完在第 ${list.firstVisibleItemIndex} 项", list.firstVisibleItemIndex < scrolled)
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun 移到别的控件上才松开的不算点() {
        screen.show {
            Column {
                Item("甲")
                Item("乙")
            }
        }
        with(screen) { drag(node("甲").at(0.5f, 0.5f), node("乙").at(0.5f, 0.5f)) }
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun 鼠标右键什么都不做_焦点还在() {
        screen.show {
            Column {
                Item("甲")
                Item("乙")
            }
        }
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN)
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN)
        screen.assertFocused("乙")
        screen.tap("甲", Pointer.MOUSE_RIGHT)
        assertEquals(emptyList<String>(), done)
        screen.assertFocused("乙")
    }

    @Test
    fun 点面板的空白处不会点到下面的_点面板外面收起() {
        var open by mutableStateOf(true)
        screen.show {
            Box(Modifier.fillMaxSize()) {
                Column {
                    Item("甲")
                    Item("乙")
                    Item("丙")
                }
                if (open) {
                    Box(Modifier.fillMaxSize().testTag("外面").pointerTap { open = false })
                    Box(Modifier.size(200.dp, 400.dp).testTag("面板").blocksPointer().align(Alignment.TopStart))
                }
            }
        }
        screen.tap(screen.compose.onNodeWithTag("面板"), y = 0.1f)
        assertEquals(true, open)
        screen.tap(screen.compose.onNodeWithTag("外面"), x = 0.8f, y = 0.1f)
        assertEquals(false, open)
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun 弹出的选项面板里能点_选了就收起() {
        var open by mutableStateOf(true)
        screen.show {
            Column { Item("甲") }
            if (open) {
                ChoicePanel(
                    title = "选一个",
                    options = listOf("一", "二", "三"),
                    isSelected = { it == "一" },
                    label = { "选项$it" },
                    onSelect = { done += it },
                    onDismiss = { open = false },
                )
            }
        }
        screen.tap("选项三")
        assertEquals(listOf("三"), done)
        assertEquals(false, open)
        screen.node("甲").assertIsDisplayed()
    }

    @Composable
    private fun Item(name: String, enabled: Boolean = true) = ActionListItem(
        onClick = { done += name },
        headlineContent = { Text(name) },
        enabled = enabled,
        onLongClick = { done += "长按$name" },
    )
}
