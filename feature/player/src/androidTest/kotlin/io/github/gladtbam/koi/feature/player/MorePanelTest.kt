package io.github.gladtbam.koi.feature.player

import android.view.KeyEvent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.model.ControlButton
import io.github.gladtbam.koi.core.model.LoadingDisplay
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.controlButtonText
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** “更多”面板比屏幕长，从里面的一页返回时，焦点要回到打开它的那一行。 */
class MorePanelTest {
    @get:Rule
    val screen = KoiScreen()

    private fun string(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private val opened = mutableListOf<ControlButton>()

    private fun show(
        from: SidePanel?,
        seriesId: String? = "series",
        buttons: List<ControlButton> = emptyList(),
        fromButton: ControlButton? = null,
    ) = screen.show {
        val density = LocalDensity.current
        // 界面大小调到最大时，一屏放不下这么多行
        CompositionLocalProvider(LocalDensity provides Density(density.density * 1.3f, density.fontScale)) {
            MorePanel(
                item = MediaItem(id = "e1", type = MediaType.EPISODE, name = "第一集", seriesId = seriesId),
                favorites = FavoriteMarks(item = false, series = false),
                onFavoriteChange = { _, _ -> },
                screenshots = ScreenshotsState(),
                buttons = buttons,
                onOpen = { opened += it },
                from = from,
                fromButton = fromButton,
                onOpenAbout = {},
                onOpenHandover = {},
                onFrameStep = {},
                onScreenshot = {},
                onScreenshotSubtitlesChange = {},
                onChildLock = {},
                onOpenScreenshots = {},
                loadingDisplay = LoadingDisplay.OFF,
                onOpenLoadingDisplay = {},
            )
        }
    }

    @Test
    fun 从收进来的按钮返回_焦点在那个按钮上() {
        show(from = null, buttons = ControlButton.entries, fromButton = ControlButton.SLEEP_TIMER)
        screen.assertFocused(string(controlButtonText(ControlButton.SLEEP_TIMER)))
    }

    @Test
    fun 那个按钮已经没有了_焦点在第一行() {
        show(from = null, buttons = listOf(ControlButton.SUBTITLES), fromButton = ControlButton.QUALITY)
        screen.assertFocused(string(controlButtonText(ControlButton.SUBTITLES)))
    }

    @Test
    fun 从查看截图返回_焦点在打开它的那一行() {
        show(SidePanel.Screenshots)
        screen.assertFocused(string(R.string.player_screenshots))
        repeat(2) { screen.press(KeyEvent.KEYCODE_DPAD_DOWN) }
        screen.assertFocused(string(R.string.player_child_lock))
    }

    @Test
    fun 选好什么时候显示网速后返回_焦点在打开它的那一行() {
        show(SidePanel.LoadingDisplay)
        screen.assertFocused(string(UiR.string.ui_loading_display))
    }

    @Test
    fun 电影少一行_也回到打开它的那一行() {
        show(SidePanel.Screenshots, seriesId = null)
        screen.assertFocused(string(R.string.player_screenshots))
    }

    @Test
    fun 从其他设备返回_焦点也在打开它的那一行() {
        show(SidePanel.Handover)
        screen.assertFocused(string(R.string.player_handover))
    }

    @Test
    fun 从控制栏打开_焦点在第一行() {
        show(from = null)
        screen.assertFocused(string(R.string.player_about))
    }

    @Test
    fun 从控制栏收进来的按钮排在最前面() {
        show(from = null, buttons = listOf(ControlButton.SPEED, ControlButton.INFO))
        screen.assertFocused(string(UiR.string.ui_control_speed))
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(ControlButton.SPEED, ControlButton.INFO), opened)
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN)
        screen.assertFocused(string(R.string.player_about))
    }

    @Test
    fun 收进来几个按钮时返回_焦点还在打开它的那一行() {
        show(SidePanel.LoadingDisplay, buttons = ControlButton.entries)
        screen.assertFocused(string(UiR.string.ui_loading_display))
    }

    @Test
    fun 收进来几个按钮时从简介返回_焦点在简介() {
        show(SidePanel.About, buttons = ControlButton.entries)
        screen.assertFocused(string(R.string.player_about))
    }
}
