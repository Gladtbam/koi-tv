package io.github.gladtbam.koi.feature.player

import android.view.KeyEvent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.model.LoadingDisplay
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Rule
import org.junit.Test

/** “更多”面板比屏幕长，从里面的一页返回时，焦点要回到打开它的那一行。 */
class MorePanelTest {
    @get:Rule
    val screen = KoiScreen()

    private fun string(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun show(from: SidePanel?, seriesId: String? = "series") = screen.show {
        val density = LocalDensity.current
        // 界面大小调到最大时，一屏放不下这么多行
        CompositionLocalProvider(LocalDensity provides Density(density.density * 1.3f, density.fontScale)) {
            MorePanel(
                item = MediaItem(id = "e1", type = MediaType.EPISODE, name = "第一集", seriesId = seriesId),
                favorites = FavoriteMarks(item = false, series = false),
                onFavoriteChange = { _, _ -> },
                screenshots = ScreenshotsState(),
                from = from,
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
}
