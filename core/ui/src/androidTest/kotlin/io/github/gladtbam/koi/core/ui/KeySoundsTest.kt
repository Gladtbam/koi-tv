package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent
import android.view.SoundEffectConstants.CLICK
import android.view.SoundEffectConstants.NAVIGATION_LEFT
import android.view.SoundEffectConstants.NAVIGATION_RIGHT
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.KeySounds
import io.github.gladtbam.koi.core.designsystem.KoiDialog
import io.github.gladtbam.koi.core.designsystem.LocalKeySounds
import io.github.gladtbam.koi.core.designsystem.PointerRoot
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 移动焦点、按确认键时各响一声；没有动的时候不响。 */
class KeySoundsTest {

    @get:Rule
    val screen = KoiScreen()

    private val played = mutableListOf<Int>()

    /** Compose 自己会不会也响。 */
    private val composePlays = mutableSetOf<Boolean>()

    private fun show(content: @Composable () -> Unit) = screen.show {
        CompositionLocalProvider(LocalKeySounds provides KeySounds { _, effect -> played += effect }) {
            PointerRoot { content() }
        }
    }

    @Composable
    private fun Buttons(onFirst: () -> Unit = {}) {
        val first = remember { FocusRequester() }
        val view = LocalView.current
        SideEffect { view.post { composePlays += view.isSoundEffectsEnabled } }
        Row {
            Button(onClick = onFirst, modifier = Modifier.focusRequester(first)) { Text("一") }
            BasicText("二", modifier = Modifier.clickable { })
        }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            first.requestFocus()
        }
    }

    private fun assertPlayed(vararg effects: Int) {
        assertEquals(effects.toList(), played)
        assertEquals("不能响两声", setOf(false), composePlays)
        played.clear()
    }

    @Test
    fun 焦点动了才响() {
        show { Buttons() }
        screen.assertFocused("一")
        screen.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        screen.assertFocused("二")
        assertPlayed(NAVIGATION_RIGHT)
        // 右边没有了
        screen.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertPlayed()
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertPlayed(CLICK)
        screen.press(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_CENTER)
        assertPlayed(NAVIGATION_LEFT, CLICK)
        screen.press(KeyEvent.KEYCODE_MENU)
        assertPlayed()
    }

    @Test
    fun 弹窗里也响() {
        show {
            var open by remember { mutableStateOf(false) }
            Buttons(onFirst = { open = true })
            if (open) KoiDialog(onDismissRequest = { open = false }) { Buttons() }
        }
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertPlayed(CLICK)
        screen.awaitWindow()
        screen.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertPlayed(NAVIGATION_RIGHT)
    }
}
