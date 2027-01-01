package io.github.gladtbam.koi.feature.detail

import android.view.KeyEvent
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.test.platform.app.InstrumentationRegistry
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.AudioTrackTraits
import io.github.gladtbam.koi.core.data.RememberedChoice
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 详情页的“记住的选择”：清除以后焦点不跑，都清除了按钮没了，焦点回到播放。 */
class RememberedButtonTest {

    @get:Rule
    val screen = KoiScreen()

    private val audio = RememberedChoice.Audio(AudioTrackTraits(language = "jpn", title = "Main audio"))
    private val picture = RememberedChoice.Picture(PictureSize.FILL)
    private var choices by mutableStateOf<List<RememberedChoice>>(listOf(audio, picture))

    private fun string(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun open() {
        screen.show {
            val play = remember { FocusRequester() }
            val button = remember { FocusRequester() }
            Row {
                Button(onClick = {}, modifier = Modifier.focusRequester(play)) { Text("Play") }
                RememberedButton(
                    choices = choices,
                    playFocus = play,
                    onForget = { gone -> choices = if (gone == null) emptyList() else choices - gone },
                    modifier = Modifier.focusRequester(button),
                )
            }
            LaunchedEffect(Unit) {
                withFrameNanos { }
                button.requestFocus()
            }
        }
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        screen.awaitWindow()
    }

    @Test
    fun 清除一项后焦点还在那一行_收起后回到按钮() {
        open()
        screen.assertFocused("Main audio")
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf<RememberedChoice>(picture), choices)
        screen.assertFocused(string(R.string.detail_remembered_cleared))
        screen.press(KeyEvent.KEYCODE_BACK)
        screen.awaitWindow()
        screen.assertFocused(string(R.string.detail_remembered))
    }

    @Test
    fun 全部清除并收起后_焦点在播放上() {
        open()
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        screen.assertFocused(string(R.string.detail_remembered_clear_all))
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(emptyList<RememberedChoice>(), choices)
        screen.assertFocused(string(R.string.detail_remembered_clear_all))
        screen.press(KeyEvent.KEYCODE_BACK)
        screen.awaitWindow()
        screen.assertFocused("Play")
    }
}
