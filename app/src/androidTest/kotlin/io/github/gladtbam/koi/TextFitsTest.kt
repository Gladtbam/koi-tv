package io.github.gladtbam.koi

import android.view.KeyEvent
import io.github.gladtbam.koi.core.data.AppLanguage
import io.github.gladtbam.koi.core.model.ScreenMargin
import io.github.gladtbam.koi.core.model.UiScale
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.feature.detail.R as DetailR
import io.github.gladtbam.koi.feature.player.R as PlayerR
import io.github.gladtbam.koi.feature.settings.R as SettingsR
import io.github.gladtbam.koi.feature.settings.SettingsCategory
import io.github.gladtbam.koi.feature.settings.SettingsCategoryScreen
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * 界面调到最大时，设置、登录和播放页的面板里的文字都要显示得全。一种语言跑一遍；加了页面就在 PAGES 里加上。
 *
 * 片名、简介这些来自服务器的长文字本来就会截断，不在这里查。
 */
@RunWith(Parameterized::class)
class TextFitsTest(private val language: AppLanguage) {

    private val koi = KoiUnderTest()
    private val viewer = koi.viewer
    private val cutOff = sortedSetOf<String>()

    @Test
    fun 每一页的文字都放得下() {
        koi.open(language, UiScale.entries.last())
        koi.change { it.copy(screenMarginPercent = ScreenMargin.RANGE.last) }
        for ((name, page) in PAGES) {
            koi.show(page)
            look(name)
        }
        koi.chooseFoundServer()
        look("局域网里找到的地址")
        // 后面逐行按时会打开简洁界面，那时不问
        koi.askAboutLanAddress()
        look("添加局域网地址")
        koi.useAddresses(FakeEmbyServer.ADDRESS)
        for (category in SettingsCategory.entries) {
            koi.show { SettingsCategoryScreen(category, row = null, onOpen = {}) }
            look(category.name)
            koi.show { SettingsCategoryScreen(category, row = null, onOpen = {}) }
            lookIntoPanels(category.name)
        }
        assertEquals("显示不全的文字", emptySet<String>(), cutOff)
    }

    @Test
    fun 播放页的控制栏和面板里的文字都放得下() {
        koi.open(language, UiScale.entries.last())
        koi.change { it.copy(screenMarginPercent = ScreenMargin.RANGE.last) }
        koi.playFilm()
        for ((button, insides) in PLAYER_PANELS) {
            for (inside in listOf(null) + insides) {
                val name = koi.string(button)
                viewer.waitUntil("控制栏上的“$name”") {
                    viewer.click(name) || false.also { viewer.press(KeyEvent.KEYCODE_MENU) }
                }
                viewer.pause()
                val title = inside?.let(koi::string)
                if (title != null) {
                    viewer.waitUntil("“$name”里的“$title”") {
                        viewer.click(title) || false.also { viewer.scrollDown() }
                    }
                    viewer.pause()
                }
                look(listOfNotNull(name, title).joinToString(" › "))
                repeat(if (inside == null) 1 else 2) { viewer.press(KeyEvent.KEYCODE_BACK) }
            }
        }
        viewer.leavePlayer(koi.string(DetailR.string.detail_play))
        assertEquals("显示不全的文字", emptySet<String>(), cutOff)
    }

    private fun look(where: String) {
        cutOff += viewer.cutOffInWholePage().map { "$where：$it" }
    }

    /** 从上到下把每一行都按一下，看弹出的面板。开关按了以后多出来的几行也看得到。 */
    private fun lookIntoPanels(where: String) {
        val page = viewer.window()
        val pressed = LEAVE_ALONE.mapTo(mutableSetOf()) { koi.string(it) }
        do {
            for (row in viewer.clickable()) {
                if (pressed.any { row.startsWith(it) } || !pressed.add(row) || !viewer.click(row)) continue
                viewer.pause()
                if (viewer.window() === page) continue
                look("$where › $row")
                viewer.press(KeyEvent.KEYCODE_BACK)
                viewer.waitUntil("面板关掉") { viewer.window() === page }
            }
        } while (viewer.scrollDown())
        look(where)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun languages() = listOf(AppLanguage.ENGLISH, AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.TRADITIONAL_CHINESE)

        /** 播放页控制栏上打开面板的按钮，和要从那个面板里再往下打开的。 */
        private val PLAYER_PANELS = listOf(
            UiR.string.ui_control_subtitles to emptyList(),
            UiR.string.ui_control_audio to emptyList(),
            UiR.string.ui_control_quality to emptyList(),
            UiR.string.ui_control_picture to emptyList(),
            UiR.string.ui_control_speed to emptyList(),
            UiR.string.ui_control_sleep_timer to emptyList(),
            UiR.string.ui_control_jump_to_time to emptyList(),
            UiR.string.ui_control_info to emptyList(),
            PlayerR.string.player_more to listOf(
                PlayerR.string.player_about,
                PlayerR.string.player_screenshots,
                UiR.string.ui_loading_display,
            ),
        )

        /** 会离开 Koi，或者退出账号的几行。 */
        private val LEAVE_ALONE = listOf(SettingsR.string.settings_sign_out, SettingsR.string.settings_start_on_boot)
    }
}
