package io.github.gladtbam.koi.feature.detail

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 单集多的一季，用遥控器上的数字键输入集数。 */
class EpisodeNumberTest {

    @get:Rule
    val screen = KoiScreen()

    private var count by mutableStateOf(40)
    private val opened = mutableListOf<String>()

    private fun show() = screen.show {
        val memory = rememberFocusMemory()
        val episodes = List(count) {
            MediaItem(
                id = "e${it + 1}",
                type = MediaType.EPISODE,
                name = "出发",
                seasonNumber = 1,
                episodeNumber = it + 1,
            )
        }
        Box(Modifier.focusMemoryContainer(memory)) {
            RestoreFocusEffect(memory, "e")
            Column {
                EpisodeRow(
                    entries = episodeEntries(episodes, emptyList()),
                    targetId = null,
                    focusMemory = memory,
                    defaultFocusFirst = true,
                    onOpenItem = { opened += it },
                    onItemMenu = {},
                    onEpisodeFocused = {},
                )
            }
        }
    }

    @Test
    fun 输入集数跳到那一集() {
        show()
        screen.press(KeyEvent.KEYCODE_3)
        screen.awaitWindow()
        screen.press(KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_DPAD_CENTER)
        screen.awaitWindow()
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("e35"), opened)
    }

    @Test
    fun 正在输入时服务器上删了几集_不再分段_不崩溃() {
        show()
        screen.press(KeyEvent.KEYCODE_3)
        screen.awaitWindow()
        screen.compose.runOnUiThread { count = 20 }
        screen.compose.waitForIdle()
        screen.awaitWindow()
        // 又能分段了，也不自己弹出来
        screen.compose.runOnUiThread { count = 40 }
        screen.compose.waitForIdle()
        screen.awaitWindow()
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, opened.size)
    }
}
