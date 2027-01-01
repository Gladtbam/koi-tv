package io.github.gladtbam.koi.feature.player

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SubtitlePanelTest {

    @get:Rule
    val screen = KoiScreen()

    private val pressed = mutableListOf<String>()
    private var showsHdr by mutableStateOf(false)
    private var state by mutableStateOf(
        PlayerUiState.Ready(
            item = MediaItem(id = "e1", type = MediaType.EPISODE, name = "第一集"),
            subtitleOptions = listOf(track(2, "ass", "特效组"), track(3, "subrip", "文字组"), track(4, "pgssub", "蓝光组")),
            selectedSubtitle = 2,
        ),
    )

    private fun track(index: Int, codec: String, title: String) = SubtitleOption(
        SubtitleTrack(
            index,
            codec,
            "chi",
            title,
            isDefault = false,
            isForced = false,
            isExternal = false,
            isHearingImpaired = false,
        ),
        available = true,
    )

    private fun string(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun show() = screen.show {
        SubtitlePanel(
            state = state,
            showsHdr = showsHdr,
            onSelectSubtitle = {
                pressed += "字幕 $it"
                state = state.copy(selectedSubtitle = it)
            },
            onSelectSecondarySubtitle = { pressed += "第二条 $it" },
            onSubtitleDelayChange = {
                state = state.copy(subtitleTiming = state.subtitleTiming.copy(it(state.subtitleTiming.delayMillis)))
            },
            onAlignSubtitles = { pressed += "校正" },
            onSubtitleLookChange = { state = state.copy(subtitleLook = it(state.subtitleLook)) },
            onAddFromPhone = { pressed += "从手机添加" },
            onSearchOnline = { pressed += "在线搜索" },
        )
    }

    private fun up(times: Int = 1) = repeat(times) { screen.press(KeyEvent.KEYCODE_DPAD_UP) }

    private fun down(times: Int = 1) = repeat(times) { screen.press(KeyEvent.KEYCODE_DPAD_DOWN) }

    private val left = KeyEvent.KEYCODE_DPAD_LEFT
    private val right = KeyEvent.KEYCODE_DPAD_RIGHT
    private val ok = KeyEvent.KEYCODE_DPAD_CENTER

    @Test
    fun 焦点先在当前字幕上_往上依次是关闭_亮度_大小_校正和时间() {
        show()
        screen.assertFocused("特效组")
        up()
        screen.assertFocused(string(R.string.player_subtitles_off))
        up()
        screen.assertFocused(string(R.string.player_subtitle_brightness))
        screen.press(left, left, right)
        assertEquals(90, state.subtitleLook.brightnessPercent)
        screen.press(ok)
        assertEquals(100, state.subtitleLook.brightnessPercent)
        up()
        screen.assertFocused(string(R.string.player_subtitle_size))
        screen.press(right, right)
        assertEquals(120, state.subtitleLook.assSizePercent)
        screen.press(ok)
        assertEquals(100, state.subtitleLook.assSizePercent)
        up()
        screen.press(ok)
        assertEquals(listOf("校正"), pressed)
        up()
        screen.assertFocused(string(R.string.player_subtitle_delay))
        screen.press(right, right, left)
        assertEquals(100, state.subtitleTiming.delayMillis)
        screen.press(ok)
        assertEquals(0, state.subtitleTiming.delayMillis)
    }

    @Test
    fun HDR_画面调的是自己的亮度() {
        showsHdr = true
        show()
        up(2)
        screen.press(left, left)
        screen.assertFocused(string(R.string.player_subtitle_brightness_hint_hdr_reset))
        assertEquals(80, state.subtitleLook.hdrBrightnessPercent)
        assertEquals(100, state.subtitleLook.brightnessPercent)

        showsHdr = false
        screen.compose.waitForIdle()
        screen.press(left)
        assertEquals(80, state.subtitleLook.hdrBrightnessPercent)
        assertEquals(90, state.subtitleLook.brightnessPercent)
    }

    @Test
    fun 换成文字字幕后没有大小_关掉后只剩字幕列表() {
        show()
        down()
        screen.press(ok)
        screen.assertFocused("文字组")
        screen.node(string(R.string.player_subtitle_size)).assertDoesNotExist()
        up(2)
        screen.assertFocused(string(R.string.player_subtitles_off))
        screen.press(ok)
        screen.assertFocused(string(R.string.player_subtitles_off))
        screen.node(string(R.string.player_subtitle_brightness)).assertDoesNotExist()
        screen.node(string(R.string.player_secondary_subtitles_off)).assertDoesNotExist()
        assertEquals(listOf("字幕 3", "字幕 null"), pressed)
    }

    @Test
    fun 图形字幕调的是自己的大小_ASS_和它一起显示时各有一行() {
        state = state.copy(selectedSubtitle = 4)
        show()
        screen.assertFocused("蓝光组")
        screen.node(string(R.string.player_subtitle_size)).assertDoesNotExist()
        up(5)
        screen.assertFocused(string(R.string.player_bitmap_subtitle_size))
        screen.press(right, right, left)
        assertEquals(110, state.subtitleLook.bitmapSizePercent)
        assertEquals(100, state.subtitleLook.assSizePercent)

        state = state.copy(selectedSecondarySubtitle = 2)
        screen.compose.waitForIdle()
        up()
        screen.assertFocused(string(R.string.player_subtitle_size))
    }

    @Test
    fun 第二条不列出第一条_能管理字幕的账号才有在线搜索() {
        state = state.copy(remoteSubtitlesAllowed = true)
        show()
        down(3)
        screen.assertFocused(string(R.string.player_secondary_subtitles_off))
        down(2)
        screen.assertFocused("蓝光组")
        screen.press(ok)
        down()
        screen.press(ok)
        down()
        screen.press(ok)
        assertEquals(listOf("第二条 4", "从手机添加", "在线搜索"), pressed)

        state = state.copy(remoteSubtitlesAllowed = false)
        screen.compose.waitForIdle()
        screen.node(string(R.string.player_subtitle_search_online)).assertDoesNotExist()
    }
}
