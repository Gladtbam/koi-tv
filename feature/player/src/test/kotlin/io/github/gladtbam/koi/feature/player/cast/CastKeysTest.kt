package io.github.gladtbam.koi.feature.player.cast

import android.view.KeyEvent
import androidx.media3.common.Player
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.feature.player.AudioOption
import io.github.gladtbam.koi.feature.player.KeyFeedback
import io.github.gladtbam.koi.feature.player.KeyInput
import io.github.gladtbam.koi.feature.player.PlaybackActions
import io.github.gladtbam.koi.feature.player.PlaybackErrorKind
import io.github.gladtbam.koi.feature.player.PlayerError
import io.github.gladtbam.koi.feature.player.PlayerOverlays
import io.github.gladtbam.koi.feature.player.Scrubber
import io.github.gladtbam.koi.feature.player.SidePanel
import io.github.gladtbam.koi.feature.player.SubtitleOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastKeysTest {
    private class Actions : PlaybackActions by unused() {
        val log = mutableListOf<String>()

        override fun play() {
            log += "play"
        }
        override fun pause() {
            log += "pause"
        }
        override fun togglePlay() {
            log += "toggle"
        }
        override fun seekNear(positionMillis: Long) {
            log += "near $positionMillis"
        }

        override fun seekTo(positionMillis: Long) {
            log += "seek $positionMillis"
        }
        override fun selectSubtitle(index: Int?) {
            log += "subtitle $index"
        }
        override fun toggleSubtitles(): Int? {
            log += "toggleSubtitles"
            return null
        }

        override var chosenAudio: Int? = null
        override fun selectAudio(index: Int) {
            log += "audio $index"
            chosenAudio = index
        }
        override fun setNightMode(enabled: Boolean) {
            log += "night $enabled"
        }
    }

    private class FixedPlayer : Player by unused() {
        override fun getCurrentPosition() = 600_000L

        override fun getDuration() = 1_800_000L
    }

    private var state = CastUiState()
    private var bindings = RemoteKeyBindings.resolveAll(emptyMap(), emptyMap())
    private val actions = Actions()
    private val overlays = PlayerOverlays()
    private val player = FixedPlayer()
    private val scrubber = Scrubber(player, actions)
    private var exits = 0
    private val feedback = mutableListOf<KeyFeedback>()
    private val keys = CastKeys(
        state = { state },
        bindings = { bindings },
        seekSeconds = { SeekSeconds() },
        player = player,
        actions = actions,
        overlays = overlays,
        scrubber = scrubber,
        onExit = { exits++ },
        onFeedback = { feedback += it(feedback.size + 1) },
    )

    private fun send(key: KeyInput): Boolean = keys.onPreviewKey(key) || keys.onKey(key)

    private fun down(keyCode: Int, repeat: Int = 0) = send(KeyInput(keyCode, down = true, repeatCount = repeat))

    private fun up(keyCode: Int) = send(KeyInput(keyCode, down = false))

    private fun press(keyCode: Int): Boolean = down(keyCode).also { up(keyCode) }

    private fun bind(keyCode: Int, action: RemoteAction) {
        bindings = bindings.copy(press = bindings.press + (keyCode to action), longPress = bindings.longPress - keyCode)
    }

    @Test
    fun `确认键播放或暂停，控制栏打开后交给焦点所在的控件`() {
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("toggle"), actions.log)
        assertTrue(overlays.controls)
        assertFalse(press(KeyEvent.KEYCODE_DPAD_CENTER))
        // 媒体键照样执行
        assertTrue(press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals(listOf("toggle", "toggle"), actions.log)
    }

    @Test
    fun `长按确认打开控制栏，松开的那一下不算按了按钮`() {
        down(KeyEvent.KEYCODE_DPAD_CENTER)
        down(KeyEvent.KEYCODE_DPAD_CENTER, repeat = 1)
        down(KeyEvent.KEYCODE_DPAD_CENTER, repeat = 2)
        assertTrue(up(KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(overlays.controls)
        assertTrue(actions.log.isEmpty())
    }

    @Test
    fun `数字键跳到片长的几成`() {
        bind(KeyEvent.KEYCODE_5, RemoteAction.JUMP_BY_DIGIT)
        assertTrue(press(KeyEvent.KEYCODE_5))
        assertEquals(listOf("seek 900000"), actions.log)
    }

    @Test
    fun `返回键一层层收起，都收起后按两次才退出`() {
        overlays.openControls()
        overlays.openPanel(SidePanel.Audio)
        press(KeyEvent.KEYCODE_BACK)
        assertNull(overlays.panel)
        overlays.controls = true
        press(KeyEvent.KEYCODE_BACK)
        assertFalse(overlays.controls)
        press(KeyEvent.KEYCODE_BACK)
        assertEquals(0, exits)
        press(KeyEvent.KEYCODE_BACK)
        assertEquals(1, exits)
    }

    @Test
    fun `出错时返回键直接退出，其他键交给错误提示`() {
        state = state.copy(error = PlayerError.Playback(PlaybackErrorKind.FILE, "ERROR"))
        assertFalse(press(KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        press(KeyEvent.KEYCODE_BACK)
        assertEquals(1, exits)
        assertTrue(actions.log.isEmpty())
    }

    @Test
    fun `没有字幕和音轨时不打开面板`() {
        bind(KeyEvent.KEYCODE_PROG_RED, RemoteAction.SUBTITLE_PANEL)
        bind(KeyEvent.KEYCODE_PROG_GREEN, RemoteAction.AUDIO_PANEL)
        assertFalse(press(KeyEvent.KEYCODE_PROG_RED))
        assertFalse(press(KeyEvent.KEYCODE_PROG_GREEN))
        assertNull(overlays.panel)

        state = state.copy(audioOptions = listOf(audio(0)), subtitleOptions = listOf(subtitle(0)))
        assertTrue(press(KeyEvent.KEYCODE_PROG_RED))
        assertEquals(SidePanel.Subtitles, overlays.panel)
        assertTrue(press(KeyEvent.KEYCODE_PROG_GREEN))
        assertEquals(SidePanel.Audio, overlays.panel)
    }

    @Test
    fun `按键换到下一条字幕和音轨`() {
        bind(KeyEvent.KEYCODE_PROG_RED, RemoteAction.NEXT_SUBTITLE)
        bind(KeyEvent.KEYCODE_PROG_GREEN, RemoteAction.NEXT_AUDIO)
        state = state.copy(
            audioOptions = listOf(audio(0), audio(1), audio(2)),
            subtitleOptions = listOf(subtitle(0)),
            selectedAudio = 0,
        )
        actions.chosenAudio = 0
        press(KeyEvent.KEYCODE_PROG_RED)
        press(KeyEvent.KEYCODE_PROG_GREEN)
        assertEquals(listOf("subtitle 0", "audio 1"), actions.log)
        assertEquals(listOf(KeyFeedback.Subtitle(0, serial = 1), KeyFeedback.Audio(1, serial = 2)), feedback)
        // 还没换好就又按了一下，从刚选的那条往下数
        press(KeyEvent.KEYCODE_PROG_GREEN)
        assertEquals("audio 2", actions.log.last())
    }

    @Test
    fun `一个键关掉和恢复字幕`() {
        bind(KeyEvent.KEYCODE_PROG_RED, RemoteAction.TOGGLE_SUBTITLES)
        state = state.copy(subtitleOptions = listOf(subtitle(0), subtitle(1)), selectedSubtitle = 1)
        press(KeyEvent.KEYCODE_PROG_RED)
        assertEquals(listOf("toggleSubtitles"), actions.log)
    }

    @Test
    fun `投屏没有的功能不处理，媒体键也不交给系统`() {
        bind(KeyEvent.KEYCODE_PROG_RED, RemoteAction.NEXT_EPISODE)
        assertFalse(press(KeyEvent.KEYCODE_PROG_RED))
        assertTrue(press(KeyEvent.KEYCODE_MEDIA_NEXT))
        assertTrue(actions.log.isEmpty())
    }

    private fun audio(index: Int) = AudioOption(
        AudioTrack(
            index = index,
            codec = "aac",
            profile = null,
            language = null,
            title = null,
            channels = 2,
            isDefault = false,
        ),
        available = true,
    )

    private fun subtitle(index: Int) = SubtitleOption(
        SubtitleTrack(
            index = index,
            codec = "ass",
            language = null,
            title = null,
            isDefault = false,
            isForced = false,
            isExternal = false,
            isHearingImpaired = false,
        ),
        available = true,
    )

    @Test
    fun `说做得了的操作都真的做了事`() {
        state = CastUiState(
            audioOptions = listOf(audio(0), audio(1)),
            subtitleOptions = listOf(subtitle(0)),
            selectedAudio = 0,
        )
        // 数字键 5：“跳到片长几成”要看是哪个数字
        val keyCode = KeyEvent.KEYCODE_5
        for (action in RemoteAction.entries) {
            overlays.controls = false
            overlays.panel = null
            scrubber.cancel()
            actions.log.clear()
            exits = 0
            bind(keyCode, action)
            val handled = press(keyCode)
            val did = actions.log.isNotEmpty() || overlays.takesFocus || scrubber.target != null || exits > 0
            assertEquals(action.name, handled, did)
        }
    }
}
