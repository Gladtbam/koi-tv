package io.github.gladtbam.koi.core.ui

import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 界面放得再大，数字盘的最后一行也按得到。 */
class NumberDialogTest {

    @get:Rule
    val screen = KoiScreen()

    @Test
    fun 屏幕放不下时_焦点移到最后一行就滚过去() {
        val typed = mutableListOf<Int>()
        screen.show {
            Enlarged {
                NumberDialog(
                    title = "很长很长很长很长很长很长很长很长的标题，要占两行",
                    note = "说明",
                    isError = false,
                    onDigit = { typed += it },
                    onDelete = {},
                    onDismiss = {},
                ) { Text("–") }
            }
        }
        screen.assertFocused("5")
        screen.press(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN)
        screen.assertFocused("0")
        screen.compose.onNodeWithText("0").assertIsDisplayed()
        screen.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf(0), typed)
    }

    /** 和“界面大小”一样改显示配置来放大，弹窗也跟着放大。比“最大”还大一些。 */
    @Composable
    private fun Enlarged(content: @Composable () -> Unit) = AndroidView(
        factory = { context ->
            val overrides = Configuration().apply {
                densityDpi = context.resources.configuration.densityDpi * 3 / 2
            }
            val enlarged = ContextThemeWrapper(context, 0).apply { applyOverrideConfiguration(overrides) }
            ComposeView(enlarged).apply { setContent { KoiTheme { content() } } }
        },
    )
}
