package io.github.gladtbam.koi.feature.settings.keys

import android.view.KeyEvent
import io.github.gladtbam.koi.core.data.RemoteAction
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.feature.settings.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.feature.settings.MainDispatcherRule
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
        assertEquals(KeyRow(RemoteKeyBindings.DIGIT_KEYS, RemoteAction.JUMP_BY_DIGIT), rows[5])
        assertEquals(KeyRow(listOf(KeyEvent.KEYCODE_CHANNEL_UP), RemoteAction.NEXT_EPISODE), rows[6])
        assertEquals(5 + 1 + RemoteKeyBindings.DEFAULTS.size - 15, rows.size)
    }

    @Test
    fun `改了一个数字键后十个分开列，自己加的键排在最后，默认键设成无操作也列出`() {
        val overrides = RemoteKeyBindings.withAction(emptyMap(), listOf(KeyEvent.KEYCODE_5), RemoteAction.PLAY_PAUSE)
            .let { RemoteKeyBindings.withAction(it, listOf(KeyEvent.KEYCODE_PROG_RED), RemoteAction.NEXT_AUDIO) }
            .let { RemoteKeyBindings.withAction(it, listOf(KeyEvent.KEYCODE_INFO), RemoteAction.NONE) }
        val rows = keyRows(overrides)
        assertTrue(rows.none { it.keys.size > 1 })
        assertEquals(KeyRow(listOf(KeyEvent.KEYCODE_5), RemoteAction.PLAY_PAUSE), rows.first { it.keys == listOf(KeyEvent.KEYCODE_5) })
        assertEquals(KeyRow(listOf(KeyEvent.KEYCODE_PROG_RED), RemoteAction.NEXT_AUDIO), rows.last())
        assertEquals(RemoteAction.NONE, rows.first { it.keys == listOf(KeyEvent.KEYCODE_INFO) }.action)
    }

    @Test
    fun `改了马上存下，恢复默认清空`() {
        val viewModel = RemoteKeysViewModel(playbackSettings)
        viewModel.setAction(RemoteKeyBindings.DIGIT_KEYS, RemoteAction.NONE)
        viewModel.setAction(listOf(KeyEvent.KEYCODE_MENU), RemoteAction.SUBTITLE_PANEL)
        assertEquals(11, viewModel.overrides.value.size)
        assertEquals(KeyRow(RemoteKeyBindings.DIGIT_KEYS, RemoteAction.NONE), keyRows(viewModel.overrides.value)[5])
        viewModel.reset()
        assertTrue(playbackSettings.current.remoteKeyBindings.isEmpty())
    }
}
