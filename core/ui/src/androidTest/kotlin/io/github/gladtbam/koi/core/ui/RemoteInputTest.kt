package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.KoiDialog
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.designsystem.RemoteInput
import io.github.gladtbam.koi.core.designsystem.component.KoiTextField
import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 手机上的遥控页面按的键、打的字，要和遥控器一样送到当前的窗口。 */
class RemoteInputTest {

    @get:Rule
    val screen = KoiScreen()

    private val done = mutableListOf<String>()

    private fun <T> onMain(block: () -> T): T =
        screen.compose.runOnUiThread(block).also { screen.compose.waitForIdle() }

    @Test
    fun 方向键移动焦点_确认和长按各做各的() {
        screen.show {
            Column {
                Item("甲")
                Item("乙")
            }
        }
        assertTrue(onMain { RemoteInput.press(KeyEvent.KEYCODE_DPAD_DOWN) })
        onMain { RemoteInput.press(KeyEvent.KEYCODE_DPAD_DOWN) }
        screen.assertFocused("乙")
        onMain { RemoteInput.press(KeyEvent.KEYCODE_DPAD_CENTER) }
        onMain { RemoteInput.press(KeyEvent.KEYCODE_DPAD_CENTER, long = true) }
        assertEquals(listOf("乙", "长按乙"), done)
    }

    @Test
    fun 弹窗开着时送到弹窗_返回键收起它() {
        var open by mutableStateOf(true)
        screen.show {
            Item("甲")
            if (open) KoiDialog(onDismissRequest = { open = false }) { Item("弹窗里的") }
        }
        assertFalse(onMain { RemoteInput.isOnPage })
        onMain { RemoteInput.press(KeyEvent.KEYCODE_DPAD_DOWN) }
        onMain { RemoteInput.press(KeyEvent.KEYCODE_DPAD_CENTER) }
        assertEquals(listOf("弹窗里的"), done)
        onMain { RemoteInput.press(KeyEvent.KEYCODE_BACK) }
        assertFalse(open)
        screen.awaitWindow()
        assertTrue(onMain { RemoteInput.isOnPage })
    }

    @Test
    fun 只有一个输入框时直接填_换掉原来的() {
        screen.show {
            Column {
                Item("甲")
                KoiTextField(rememberTextFieldState("旧的"), label = "地址")
            }
        }
        assertTrue(onMain { RemoteInput.enterText("新的") })
        screen.compose.onNode(hasText("新的")).assertExists()
    }

    @Test
    fun 有几个输入框时填有焦点的_都没有焦点就不填() {
        screen.show {
            Column {
                Item("甲")
                KoiTextField(rememberTextFieldState("一"), label = "用户名")
                KoiTextField(rememberTextFieldState("二"), label = "密码", secure = true)
            }
        }
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN)
        screen.assertFocused("甲")
        assertFalse(onMain { RemoteInput.enterText("新的") })
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(onMain { RemoteInput.enterText("新的") })
        screen.compose.onNode(hasText("新的")).assertExists()
    }

    @Test
    fun 只让用遥控器的页面和它的弹窗_手机上按什么都不管_遥控器照常() {
        var refusing by mutableStateOf(true)
        var open by mutableStateOf(false)
        screen.show {
            if (refusing) RefuseRemoteInput()
            Column {
                Item("甲")
                KoiTextField(rememberTextFieldState("旧的"), label = "地址")
            }
            if (open) KoiDialog(onDismissRequest = { open = false }) { Item("弹窗里的") }
        }
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(onMain { RemoteInput.isRefused })
        assertFalse(onMain { RemoteInput.press(KeyEvent.KEYCODE_DPAD_CENTER) })
        assertFalse(onMain { RemoteInput.enterText("新的") })
        screen.compose.onNode(hasText("旧的")).assertExists()

        onMain { open = true }
        screen.awaitWindow()
        assertTrue(onMain { RemoteInput.isRefused })
        assertFalse(onMain { RemoteInput.press(KeyEvent.KEYCODE_BACK) })
        assertTrue(open)
        assertEquals(emptyList<String>(), done)

        onMain {
            open = false
            refusing = false
        }
        screen.awaitWindow()
        assertFalse(onMain { RemoteInput.isRefused })
        assertTrue(onMain { RemoteInput.press(KeyEvent.KEYCODE_DPAD_CENTER) })
        assertEquals(listOf("甲"), done)
    }

    @Test
    fun 再按一次确认_手机连按两下不算_遥控器按才算() {
        screen.show {
            val confirmation = rememberTvConfirmation()
            ActionListItem(
                onClick = { confirmation.press { done += "退出了" } },
                headlineContent = { Text(if (confirmation.isAsking) "再按一次" else "退出") },
            )
        }
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN)
        // 两下之间界面还没来得及更新
        onMain {
            RemoteInput.press(KeyEvent.KEYCODE_DPAD_CENTER)
            RemoteInput.press(KeyEvent.KEYCODE_DPAD_CENTER)
        }
        assertEquals(emptyList<String>(), done)
        screen.compose.onNode(hasText("再按一次")).assertExists()
        assertFalse(onMain { RemoteInput.press(KeyEvent.KEYCODE_DPAD_CENTER) })
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("退出了"), done)

        // 一直没按就不问了，手机又能操作
        assertTrue(onMain { RemoteInput.press(KeyEvent.KEYCODE_DPAD_CENTER) })
        assertTrue(onMain { RemoteInput.isRefused })
        screen.compose.mainClock.advanceTimeBy(6_000)
        screen.compose.onNode(hasText("退出")).assertExists()
        assertFalse(onMain { RemoteInput.isRefused })
        assertEquals(listOf("退出了"), done)
    }

    @Test
    fun 输入PIN时不接收手机按键_输错太多次后不接收数字() {
        var check: PinCheck = PinCheck.Wrong
        val tried = mutableListOf<String>()
        screen.show {
            PinDialog(title = "PIN", errorText = "不对", length = 4, onPin = {
                tried += it
                check
            }, onDismiss = {})
        }
        screen.awaitWindow()
        assertFalse(onMain { RemoteInput.press(KeyEvent.KEYCODE_DPAD_CENTER) })
        fun type() = repeat(4) { screen.press(KeyEvent.KEYCODE_7) }
        type()
        screen.compose.onNode(hasText("不对")).assertExists()
        check = PinCheck.Blocked(waitMillis = 60_000)
        type()
        type()
        assertEquals(listOf("7777", "7777"), tried)
        screen.compose.mainClock.advanceTimeBy(61_000)
        type()
        assertEquals(3, tried.size)
    }

    @Composable
    private fun Item(name: String) = ActionListItem(
        onClick = { done += name },
        headlineContent = { Text(name) },
        onLongClick = { done += "长按$name" },
    )
}
