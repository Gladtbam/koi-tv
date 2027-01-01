package io.github.gladtbam.koi.feature.library

import android.view.KeyEvent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.data.LibraryLayout
import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 布局面板：选了布局收起，合集的开关按了还留着，焦点不跑。 */
class LayoutButtonTest {
    @get:Rule
    val screen = KoiScreen()

    private var view by mutableStateOf(LibraryView())

    private fun string(id: Int, vararg arguments: Any) =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *arguments)

    private fun show(landscape: Boolean = false, canGroup: Boolean = true) {
        val focus = FocusRequester()
        screen.show {
            LayoutButton(
                layout = view.layout,
                landscape = landscape,
                grouped = (view.groupCollections == true).takeIf { canGroup },
                groupingChosen = view.groupCollections != null,
                onChange = { view = it(view) },
                modifier = Modifier.focusRequester(focus),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        }
    }

    @Test
    fun 选横图后收起面板_再打开时焦点在它上面() {
        show()
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_DOWN)
        screen.assertFocused(string(R.string.library_layout_landscape_detail))
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(LibraryLayout.LANDSCAPE, view.layout)
        screen.assertFocused(string(R.string.library_layout_by, string(R.string.library_layout_landscape)))
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        // 按钮上也有“横图”，用选项的说明来认
        screen.assertFocused(string(R.string.library_layout_landscape_detail))
    }

    @Test
    fun 合集的开关按了以后面板还在() {
        show()
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        repeat(3) { screen.press(KeyEvent.KEYCODE_DPAD_DOWN) }
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(true, view.groupCollections)
        screen.assertFocused(string(R.string.library_group_collections))
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(false, view.groupCollections)
    }

    @Test
    fun 本来就是横图的库没有海报_不能合的没有开关() {
        show(landscape = true, canGroup = false)
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_DOWN)
        screen.assertFocused(string(R.string.library_layout_list_detail))
        // 列表就是最后一项，再往下没有开关
        repeat(3) { screen.press(KeyEvent.KEYCODE_DPAD_DOWN) }
        screen.assertFocused(string(R.string.library_layout_list_detail))
    }
}
