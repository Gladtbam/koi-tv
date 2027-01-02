package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.model.PhoneField
import io.github.gladtbam.koi.core.uitest.KoiScreen
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** “用手机输入”：填进输入框但不保存，面板和网页同开同关，焦点落在“保存”上。 */
class PhoneInputTest {

    @get:Rule
    val screen = KoiScreen()

    private val phone = object : PhoneInput {
        override val page = MutableStateFlow(PhoneInputPage(listOf("http://192.168.1.20:8790")))
        override val answers = MutableSharedFlow<Map<PhoneField, String>>(extraBufferCapacity = 1)
        var form by mutableStateOf<Map<PhoneField, String>?>(null)
        var closed = 0

        override fun open(form: Map<PhoneField, String>) {
            this.form = form
        }

        override fun close() {
            closed++
        }
    }
    private var saved: ProxyInput? = null

    private fun string(id: Int) = screen.compose.activity.getString(id)

    private fun showProxyPage(withPhone: Boolean = true) {
        screen.show {
            CompositionLocalProvider(LocalPhoneInput provides phone.takeIf { withPhone }) {
                ProxyPage(intro = "", state = ProxyUiState(loaded = true), onSave = { saved = it }, onRemove = {})
            }
        }
    }

    private fun openPanel() {
        screen.tap(string(R.string.ui_phone_input))
        screen.awaitWindow()
        screen.node("192.168.1.20").assertExists()
    }

    @Test
    fun 手机上发来的填进输入框_按了保存才生效() {
        showProxyPage()
        openPanel()
        assertEquals(
            setOf(PhoneField.PROXY_ADDRESS, PhoneField.PROXY_USER, PhoneField.PROXY_PASSWORD),
            phone.form?.keys,
        )
        // 收到的人就在发的线程上接着做，测试线程上改输入框会和主线程撞上；应用里也是在主线程上收
        screen.compose.runOnUiThread {
            phone.answers.tryEmit(
                mapOf(PhoneField.PROXY_ADDRESS to "192.168.1.3:1080", PhoneField.PROXY_PASSWORD to "pw"),
            )
        }
        screen.compose.waitUntil { phone.closed == 1 }
        screen.awaitWindow()
        screen.node("192.168.1.3:1080").assertExists()
        assertNull("还没有保存", saved)
        screen.assertFocused(string(R.string.ui_proxy_save))
        screen.press(KEYCODE_DPAD_CENTER)
        assertEquals("192.168.1.3:1080", saved?.address)
        assertEquals("pw", saved?.password)
        assertEquals("手机上没填的不动", "", saved?.user)
    }

    @Test
    fun 按返回键收起面板_网页也关掉_焦点回到按钮() {
        showProxyPage()
        openPanel()
        screen.press(KEYCODE_BACK)
        screen.compose.waitUntil { phone.closed == 1 }
        screen.awaitWindow()
        screen.press(KEYCODE_DPAD_LEFT)
        screen.assertFocused(string(R.string.ui_proxy_save))
    }

    @Test
    fun 界面最大时两个地址和说明也放得下() {
        phone.page.value = PhoneInputPage(listOf("http://192.168.100.200:8790", "http://192.168.101.201:8790"))
        showProxyPage()
        screen.tap(string(R.string.ui_phone_input))
        screen.awaitWindow()
        screen.node("192.168.101.201").assertExists()
        val hint = screen.compose.onNodeWithText(string(R.string.ui_phone_input_hint), useUnmergedTree = true)
        // 面板的宽度按 dp 定，界面放大后只是屏幕变矮
        val bottom = hint.getUnclippedBoundsInRoot().bottom
        assertTrue("$bottom", bottom <= SMALLEST_SCREEN_HEIGHT)
    }

    @Test
    fun 没有提供时不显示按钮() {
        showProxyPage(withPhone = false)
        screen.node(string(R.string.ui_phone_input)).assertDoesNotExist()
    }

    private companion object {
        /** 1080p 的电视，界面大小选“特大”时有多高。 */
        val SMALLEST_SCREEN_HEIGHT = 432.dp
    }
}
