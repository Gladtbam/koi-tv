package io.github.gladtbam.koi.feature.detail

import android.view.KeyEvent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.ui.InterfaceEffects
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.Overview
import io.github.gladtbam.koi.core.ui.OverviewPart
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Rule
import org.junit.Test

/** 详情页的简介：放不下时能移上去，按下看完整的。 */
class OverviewTest {

    @get:Rule
    val screen = KoiScreen()

    private val long = "很长的简介。".repeat(60)

    private fun show(
        text: String,
        parts: List<OverviewPart> = listOf(OverviewPart(null, text)),
        simple: Boolean = false,
    ) = screen.show {
        val play = remember { FocusRequester() }
        CompositionLocalProvider(LocalInterfaceEffects provides InterfaceEffects(simple = simple)) {
            Column(Modifier.padding(48.dp).width(500.dp)) {
                Overview(text, title = "某部剧", parts = parts, maxLines = 4)
                Button(onClick = {}, modifier = Modifier.focusRequester(play)) { Text("播放") }
            }
        }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            play.requestFocus()
        }
    }

    @Test
    fun 放不下时按下看完整的_返回后还在简介上() {
        show(long)
        screen.assertFocused("播放")
        screen.press(KeyEvent.KEYCODE_DPAD_UP)
        screen.assertFocused("很长的简介")
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        screen.awaitWindow()
        screen.node("某部剧").assertIsDisplayed()
        screen.press(KeyEvent.KEYCODE_BACK)
        screen.awaitWindow()
        screen.assertFocused("很长的简介")
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN)
        screen.assertFocused("播放")
    }

    @Test
    fun 放得下时焦点不经过它() {
        show("很短的简介")
        screen.press(KeyEvent.KEYCODE_DPAD_UP)
        screen.assertFocused("播放")
    }

    @Test
    fun 这一季另有简介时_短的也能按下_两段都写() {
        show("整部剧讲什么", parts = listOf(OverviewPart(null, "整部剧讲什么"), OverviewPart("第 2 季", "这一季讲什么")))
        screen.press(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        screen.awaitWindow()
        screen.node("第 2 季").assertIsDisplayed()
        screen.node("这一季讲什么").assertIsDisplayed()
    }

    @Test
    fun 简洁界面里不能按() {
        show(long, simple = true)
        screen.press(KeyEvent.KEYCODE_DPAD_UP)
        screen.assertFocused("播放")
    }
}
