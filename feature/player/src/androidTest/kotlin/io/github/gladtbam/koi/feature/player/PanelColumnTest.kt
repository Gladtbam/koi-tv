package io.github.gladtbam.koi.feature.player

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 播放页的右侧面板：行数在变时，焦点所在的一行不动。 */
class PanelColumnTest {

    @get:Rule
    val screen = KoiScreen()

    private var above by mutableStateOf(0)
    private var tracks by mutableStateOf((1..12).toList())
    private val first = FocusRequester()

    private fun show() = screen.show {
        Box(Modifier.fillMaxSize()) {
            // 面板后面的控制栏：焦点没处放时系统会给它
            Row("面板外面")
            PanelColumn("字幕", Modifier.align(Alignment.TopEnd), onFocusedRowGone = { first.requestFocus() }) {
                item(key = "first") { Row("关闭字幕", Modifier.focusRequester(first)) }
                items((1..above).toList(), key = { "above/$it" }) { Row("新的$it") }
                items(tracks, key = { "track/$it" }) { Row("第${it}条") }
            }
        }
        FocusOnOpen(first)
    }

    @Composable
    private fun Row(text: String, modifier: Modifier = Modifier) =
        ActionListItem(onClick = {}, headlineContent = { Text(text) }, modifier = modifier)

    private fun top(text: String) = screen.node(text).fetchSemanticsNode().positionOnScreen.y

    @Test
    fun 上面多出几行时_焦点所在的一行留在原来的位置() {
        show()
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        screen.assertFocused("第3条")
        val before = top("第3条")
        above = 5
        screen.compose.waitForIdle()
        screen.assertFocused("第3条")
        assertEquals(before, top("第3条"), 1f)
        // 多出来的就在上面，按上键到得了
        screen.press(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP)
        screen.assertFocused("新的5")
    }

    @Test
    fun 焦点所在的一行没了_焦点放到第一行() {
        show()
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        screen.assertFocused("第2条")
        tracks = listOf(1, 3)
        screen.compose.waitForIdle()
        screen.assertFocused("关闭字幕")
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN)
        screen.assertFocused("第1条")
    }
}
