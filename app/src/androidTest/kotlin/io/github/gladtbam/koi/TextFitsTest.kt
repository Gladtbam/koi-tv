package io.github.gladtbam.koi

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import io.github.gladtbam.koi.core.data.AppLanguage
import io.github.gladtbam.koi.core.model.UiScale
import io.github.gladtbam.koi.feature.detail.R as DetailR
import io.github.gladtbam.koi.feature.login.AccountChooserScreen
import io.github.gladtbam.koi.feature.login.LoginHeadersScreen
import io.github.gladtbam.koi.feature.login.LoginProxyScreen
import io.github.gladtbam.koi.feature.login.ServerSelectScreen
import io.github.gladtbam.koi.feature.player.R as PlayerR
import io.github.gladtbam.koi.feature.player.soundtest.SoundTestScreen
import io.github.gladtbam.koi.feature.settings.R as SettingsR
import io.github.gladtbam.koi.feature.settings.SettingsCategory
import io.github.gladtbam.koi.feature.settings.SettingsCategoryScreen
import io.github.gladtbam.koi.feature.settings.SettingsScreen
import io.github.gladtbam.koi.feature.settings.account.AccountNamesScreen
import io.github.gladtbam.koi.feature.settings.connection.ConnectionScreen
import io.github.gladtbam.koi.feature.settings.device.DeviceCapabilitiesScreen
import io.github.gladtbam.koi.feature.settings.fonts.FontsScreen
import io.github.gladtbam.koi.feature.settings.home.HomeLayoutScreen
import io.github.gladtbam.koi.feature.settings.keys.RemoteKeysScreen
import io.github.gladtbam.koi.feature.settings.legal.LegalDocument
import io.github.gladtbam.koi.feature.settings.legal.LegalDocumentScreen
import io.github.gladtbam.koi.feature.settings.licenses.LicensesScreen
import io.github.gladtbam.koi.feature.settings.screensaver.ScreensaverSettingsScreen
import io.github.gladtbam.koi.feature.settings.search.SettingsSearchScreen
import io.github.gladtbam.koi.feature.settings.server.CustomHeadersScreen
import io.github.gladtbam.koi.feature.settings.server.ServerAddressesScreen
import io.github.gladtbam.koi.feature.settings.server.ServerProxyScreen
import io.github.gladtbam.koi.feature.settings.server.ServerWakeScreen
import io.github.gladtbam.koi.feature.settings.storage.StorageScreen
import io.github.gladtbam.koi.feature.settings.subtitles.TextSubtitleStyleScreen
import io.github.gladtbam.koi.feature.settings.transfer.SettingsTransferScreen
import io.github.gladtbam.koi.feature.settings.update.MirrorScreen
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * 界面调到最大时，设置、登录和播放页的面板里的文字都要显示得全。一种语言跑一遍；加了页面就在 [PAGES] 里加上。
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
        for ((name, page) in PAGES) {
            koi.show(page)
            look(name)
        }
        koi.chooseFoundServer()
        look("局域网里找到的地址")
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
                    check(viewer.click(title)) { "“$name”里没有“$title”：${viewer.labels()}" }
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
            PlayerR.string.player_subtitles to emptyList(),
            PlayerR.string.player_audio to emptyList(),
            PlayerR.string.player_quality to emptyList(),
            PlayerR.string.player_picture to emptyList(),
            PlayerR.string.player_speed to emptyList(),
            PlayerR.string.player_sleep_timer to emptyList(),
            PlayerR.string.player_jump_to_time to emptyList(),
            PlayerR.string.player_info to emptyList(),
            PlayerR.string.player_more to listOf(PlayerR.string.player_about, PlayerR.string.player_screenshots),
        )

        /** 会离开 Koi，或者退出账号的几行。 */
        private val LEAVE_ALONE = listOf(SettingsR.string.settings_sign_out, SettingsR.string.settings_start_on_boot)

        private val PAGES: List<Pair<String, @Composable () -> Unit>> = listOf(
            "选择账号" to { AccountChooserScreen(onAddAccount = {}) },
            "选择服务器" to { ServerSelectScreen({}, {}, {}, {}) },
            "登录用的请求头" to { LoginHeadersScreen() },
            "登录用的代理" to { LoginProxyScreen() },
            "设置" to { SettingsScreen(onOpenCategory = {}, onSearch = {}) },
            "文字字幕样式" to { TextSubtitleStyleScreen() },
            "字体" to { FontsScreen() },
            "遥控器按键" to { RemoteKeysScreen() },
            "首页和侧栏" to { HomeLayoutScreen() },
            "服务器地址" to { ServerAddressesScreen() },
            "唤醒服务器" to { ServerWakeScreen() },
            "下载镜像" to { MirrorScreen() },
            "自定义请求头" to { CustomHeadersScreen() },
            "账号名称" to { AccountNamesScreen() },
            "代理" to { ServerProxyScreen() },
            "连接和测速" to { ConnectionScreen() },
            "导出和导入" to { SettingsTransferScreen() },
            "设备能力" to { DeviceCapabilitiesScreen() },
            "声音测试" to { SoundTestScreen() },
            "存储占用" to { StorageScreen() },
            "屏保" to { ScreensaverSettingsScreen(onPreview = {}) },
            "开源许可" to { LicensesScreen(onOpen = {}) },
            "搜索设置" to { SettingsSearchScreen(onOpen = { _, _ -> }) },
            "隐私政策" to { LegalDocumentScreen(LegalDocument.PRIVACY) },
            "使用条款" to { LegalDocumentScreen(LegalDocument.TERMS) },
        )
    }
}
