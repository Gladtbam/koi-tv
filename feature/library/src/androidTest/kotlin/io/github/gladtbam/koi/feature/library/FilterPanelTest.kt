package io.github.gladtbam.koi.feature.library

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.Genre
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 筛选面板盖在网格上：点它的空白处、在里面按方向键，都不会碰到后面的卡片。 */
class FilterPanelTest {

    @get:Rule
    val screen = KoiScreen()

    private var open by mutableStateOf(true)
    private val opened = mutableListOf<Int>()

    /** 选了的，和面板上显示的：测试里让显示慢一步。 */
    private var chosen = BrowseFilter()
    private var shown by mutableStateOf(BrowseFilter())

    private fun show() = screen.show {
        Box(Modifier.fillMaxSize()) {
            Column { repeat(12) { ActionListItem(onClick = { opened += it }, headlineContent = { Text("卡片$it") }) } }
            if (open) {
                FilterPanel(
                    kind = BrowseKind.MOVIES,
                    filter = shown,
                    options = FilterOptions(genres = listOf(Genre("1", "悬疑"), Genre("2", "推理"))),
                    failed = false,
                    fixed = null,
                    onRetry = {},
                    onChange = { chosen = it(chosen) },
                    onClose = { open = false },
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
        }
    }

    @Test
    fun 点面板的空白处什么都不会发生() {
        show()
        // 右下角：条件只有几行，排不到这里
        with(screen) {
            val corner =
                Offset(compose.activity.window.decorView.width - 60f, compose.activity.window.decorView.height - 60f)
            drag(corner, corner)
        }
        assertTrue(open)
        assertEquals(emptyList<Int>(), opened)
    }

    @Test
    fun 选几个类型时连按_显示还没跟上也不会漏掉前一个() {
        show()
        // 看没看过、收藏、类型
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        screen.press(
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_CENTER,
        )
        assertEquals(setOf("1", "2"), chosen.genreIds)
    }

    @Test
    fun 焦点留在面板里_返回键收起() {
        show()
        screen.press(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(emptyList<Int>(), opened)
        // 按确认打开的是选项，先收起它
        screen.press(KeyEvent.KEYCODE_BACK)
        assertTrue(open)
        screen.press(KeyEvent.KEYCODE_BACK)
        assertFalse(open)
    }
}
