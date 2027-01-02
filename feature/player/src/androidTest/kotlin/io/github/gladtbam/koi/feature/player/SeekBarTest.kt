package io.github.gladtbam.koi.feature.player

import android.view.KeyEvent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.uitest.KoiScreen
import io.github.gladtbam.koi.core.uitest.Pointer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 用手指和鼠标点、拖进度条：松开时才跳，拖到最右边也不会直接放完。 */
class SeekBarTest {

    @get:Rule
    val screen = KoiScreen()

    private val length = 1_000_000L
    private val seeks = mutableListOf<Long>()

    private fun show() = screen.show {
        val player = remember {
            object : Player by unused() {
                override fun getCurrentPosition() = 0L
                override fun getDuration() = length
            }
        }
        val scrubber = remember { Scrubber(player, onSeek = { seeks += it }) }
        val below = remember { FocusRequester() }
        Column(Modifier.padding(64.dp)) {
            SeekBar(
                player = player,
                scrubber = scrubber,
                isPlaying = false,
                positionMillis = scrubber.target ?: 0,
                bufferedMillis = 0,
                durationMillis = length,
                chapters = emptyList(),
                segments = emptyList(),
                focusRequester = remember { FocusRequester() },
                downTarget = below,
                onScrub = { _, _ -> },
                onCenter = { seeks += -1L },
            )
            ActionListItem(onClick = {}, headlineContent = { Text("下面的按钮") }, modifier = Modifier.focusRequester(below))
        }
    }

    private val bar get() = screen.compose.run {
        onNodeWithContentDescription(activity.getString(R.string.player_seek_bar))
    }

    @Test
    fun 点哪里跳到哪里_只跳一次() {
        show()
        screen.tap(bar, x = 0.25f)
        assertEquals(1, seeks.size)
        assertEquals(length * 0.25, seeks.single().toDouble(), length * 0.01)
        screen.tap(bar, x = 0.75f, pointer = Pointer.MOUSE)
        assertEquals(length * 0.75, seeks.last().toDouble(), length * 0.01)
        assertEquals(2, seeks.size)
    }

    @Test
    fun 拖动时不跳_松开才跳_拖过头停在结尾前面() {
        show()
        with(screen) { drag(bar.at(0.1f, 0.5f), bar.at(1f, 0.5f).copy(x = 1910f)) }
        assertEquals(1, seeks.size)
        assertTrue(seeks.single() in (length * 0.9).toLong() until length)
    }

    @Test
    fun 按下键到下面的按钮() {
        show()
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        screen.assertFocused("下面的按钮")
    }
}
