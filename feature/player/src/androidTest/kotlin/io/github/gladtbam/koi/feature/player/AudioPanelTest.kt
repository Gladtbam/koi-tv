package io.github.gladtbam.koi.feature.player

import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SoundOutputKind
import io.github.gladtbam.koi.core.uitest.KoiScreen
import io.github.gladtbam.koi.player.engine.SoundOutputChoice
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AudioPanelTest {

    @get:Rule
    val screen = KoiScreen()

    private val title =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.player_output)
    private val hdmi = SoundOutput(SoundOutputKind.HDMI)
    private val headphones = SoundOutput(SoundOutputKind.BLUETOOTH, "名字特别长的一副蓝牙耳机 WH-1000XM5 Limited Edition")

    private val outputs = object : SoundOutputChoice {
        override val current = MutableStateFlow(hdmi)
        override val connected = MutableStateFlow(listOf(hdmi, headphones))
        override val chosen = MutableStateFlow<SoundOutput?>(null)

        override fun choose(output: SoundOutput?) {
            chosen.value = output
        }
    }

    private fun show() = screen.show {
        AudioPanel(
            state = PlayerUiState.Ready(item = MediaItem(id = "e1", type = MediaType.EPISODE, name = "第一集")),
            onSelect = {},
            onVolumeLevelingChange = {},
            onNightModeChange = {},
            onDialogueBoostChange = {},
            onStereoSideChange = {},
            onStepVolumeBoost = {},
            onResetVolumeBoost = {},
            onAudioDelayChange = {},
            outputs = outputs,
            passthrough = false,
        )
    }

    private fun press(key: Int, expected: SoundOutput?) {
        screen.press(key)
        assertEquals(expected, outputs.chosen.value)
    }

    @Test
    fun 左右键选声音从哪个设备出来_确认键恢复自动_断开的当作自动() {
        show()
        repeat(4) { if (!screen.hasFocus(title)) screen.press(KeyEvent.KEYCODE_DPAD_DOWN) }
        press(KeyEvent.KEYCODE_DPAD_LEFT, null)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, hdmi)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, headphones)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, headphones)
        press(KeyEvent.KEYCODE_DPAD_CENTER, null)

        press(KeyEvent.KEYCODE_DPAD_RIGHT, hdmi)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, headphones)
        outputs.connected.value = listOf(SoundOutput(SoundOutputKind.SPEAKER), hdmi)
        screen.compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_RIGHT, SoundOutput(SoundOutputKind.SPEAKER))

        // 只剩一个时没有可选的
        outputs.connected.value = listOf(hdmi)
        screen.compose.waitForIdle()
        screen.node(title).assertDoesNotExist()
    }
}
