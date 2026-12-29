package io.github.gladtbam.koi.feature.settings.keys

import android.view.KeyEvent
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RemoteKeysViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val playbackSettings = FakePlaybackSettingsRepository()

    @Test
    fun `方向键在前，十个数字键合成一行，其他默认的键在后`() {
        val rows = keyRows(emptyMap())
        assertEquals(RemoteKeyBindings.NAVIGATION_KEYS, rows.take(5).map { it.keys.single() })
        assertEquals(
            KeyRow(listOf(KeyEvent.KEYCODE_DPAD_CENTER), RemoteAction.PLAY_PAUSE, RemoteAction.SHOW_CONTROLS),
            rows[0],
        )
        assertEquals(
            KeyRow(listOf(KeyEvent.KEYCODE_DPAD_UP), RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD, RemoteAction.NEXT_AUDIO),
            rows[1],
        )
        // 左右键按住是快退快进，没有长按
        assertEquals(KeyRow(listOf(KeyEvent.KEYCODE_DPAD_LEFT), RemoteAction.SCRUB_BACK, null), rows[3])
        assertEquals(KeyRow(RemoteKeyBindings.DIGIT_KEYS, RemoteAction.NONE), rows[5])
        assertEquals(KeyRow(listOf(KeyEvent.KEYCODE_MENU), RemoteAction.SHOW_CONTROLS), rows[6])
        assertEquals(5 + 1 + RemoteKeyBindings.DEFAULTS.size - 5, rows.size)
    }

    @Test
    fun `只设了长按的键也列出`() {
        val long =
            RemoteKeyBindings.withLongPressAction(
                emptyMap(),
                listOf(KeyEvent.KEYCODE_PROG_BLUE),
                RemoteAction.PLAYBACK_INFO,
            )
        val rows = keyRows(emptyMap(), long)
        assertEquals(
            KeyRow(listOf(KeyEvent.KEYCODE_PROG_BLUE), RemoteAction.NONE, RemoteAction.PLAYBACK_INFO),
            rows.last(),
        )
    }

    @Test
    fun `改了一个数字键后十个分开列，自己加的键排在最后，默认键设成无操作也列出`() {
        val overrides = RemoteKeyBindings.withAction(emptyMap(), listOf(KeyEvent.KEYCODE_5), RemoteAction.PLAY_PAUSE)
            .let { RemoteKeyBindings.withAction(it, listOf(KeyEvent.KEYCODE_PROG_RED), RemoteAction.NEXT_AUDIO) }
            .let { RemoteKeyBindings.withAction(it, listOf(KeyEvent.KEYCODE_MENU), RemoteAction.NONE) }
        val rows = keyRows(overrides)
        assertTrue(rows.none { it.keys.size > 1 })
        assertEquals(
            KeyRow(listOf(KeyEvent.KEYCODE_5), RemoteAction.PLAY_PAUSE),
            rows.first { it.keys == listOf(KeyEvent.KEYCODE_5) },
        )
        assertEquals(KeyRow(listOf(KeyEvent.KEYCODE_PROG_RED), RemoteAction.NEXT_AUDIO), rows.last())
        assertEquals(RemoteAction.NONE, rows.first { it.keys == listOf(KeyEvent.KEYCODE_MENU) }.action)
    }

    @Test
    fun `改了马上存下，恢复默认清空`() {
        val viewModel = RemoteKeysViewModel(playbackSettings)
        viewModel.setAction(RemoteKeyBindings.DIGIT_KEYS, RemoteAction.JUMP_BY_DIGIT)
        viewModel.setAction(listOf(KeyEvent.KEYCODE_MENU), RemoteAction.SUBTITLE_PANEL)
        viewModel.setLongPressAction(listOf(KeyEvent.KEYCODE_DPAD_DOWN), RemoteAction.SUBTITLE_PANEL)
        assertEquals(11, viewModel.overrides.value.size)
        assertEquals(1, viewModel.longPressOverrides.value.size)
        assertEquals(
            KeyRow(RemoteKeyBindings.DIGIT_KEYS, RemoteAction.JUMP_BY_DIGIT),
            keyRows(viewModel.overrides.value, viewModel.longPressOverrides.value)[5],
        )
        viewModel.reset()
        assertTrue(playbackSettings.current.remoteKeyBindings.isEmpty())
        assertTrue(playbackSettings.current.remoteLongPressBindings.isEmpty())
    }
}
