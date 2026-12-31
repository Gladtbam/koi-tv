package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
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

/** 焦点在卡片上时按遥控器的播放键。 */
class PlayKeyTest {

    @get:Rule
    val screen = KoiScreen()

    private val done = mutableListOf<String>()

    private fun show(type: MediaType, wrap: @Composable (@Composable () -> Unit) -> Unit = { it() }) = screen.show {
        val focus = remember { FocusRequester() }
        CompositionLocalProvider(LocalPlayItem provides { done += "播放 ${it.name}" }) {
            Box(Modifier.onPlayKey { done += "页面" }) {
                wrap {
                    PosterCard(
                        item = MediaItem(id = "m", type = type, name = "某部"),
                        onClick = { done += "打开" },
                        modifier = Modifier.focusRequester(focus),
                    )
                }
            }
        }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            focus.requestFocus()
        }
    }

    @Test
    fun 直接播放_按住只算一次() {
        show(MediaType.SERIES)
        screen.press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        screen.hold(KeyEvent.KEYCODE_MEDIA_PLAY)
        assertEquals(listOf("播放 某部", "播放 某部"), done)
    }

    @Test
    fun 合集不能直接播放_由页面处理() {
        show(MediaType.FOLDER)
        screen.press(KeyEvent.KEYCODE_MEDIA_PLAY)
        assertEquals(listOf("页面"), done)
    }

    @Test
    fun 别的服务器上的不能直接播放() {
        show(MediaType.MOVIE) { OtherServerItems(it) }
        screen.press(KeyEvent.KEYCODE_MEDIA_PLAY)
        assertEquals(listOf("页面"), done)
    }
}
