package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 按住卡片打开菜单；简洁界面没有菜单，按得久一点也要能打开。 */
class SimpleCardTest {

    @get:Rule
    val screen = KoiScreen()

    private val done = mutableListOf<String>()

    private fun show(simple: Boolean) {
        screen.show {
            val focus = remember { FocusRequester() }
            CompositionLocalProvider(LocalInterfaceEffects provides InterfaceEffects(simple = simple)) {
                PosterCard(
                    item = MediaItem(id = "m", type = MediaType.MOVIE, name = "某部电影"),
                    onClick = { done += "打开" },
                    modifier = Modifier.focusRequester(focus),
                    onLongClick = { done += "菜单" },
                )
            }
            LaunchedEffect(Unit) {
                withFrameNanos { }
                focus.requestFocus()
            }
        }
        screen.hold(KeyEvent.KEYCODE_DPAD_CENTER)
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    @Test
    fun 平时按住打开菜单() {
        show(simple = false)
        assertEquals(listOf("菜单", "打开"), done)
    }

    @Test
    fun 简洁界面里按住和按一下一样() {
        show(simple = true)
        assertEquals(listOf("打开", "打开"), done)
    }
}
