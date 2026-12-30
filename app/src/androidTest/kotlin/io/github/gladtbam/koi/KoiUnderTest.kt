package io.github.gladtbam.koi

import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.data.AppLanguage
import io.github.gladtbam.koi.core.data.AppLanguageSetting
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.designsystem.PointerRoot
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.UiScale
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.feature.detail.R as DetailR
import io.github.gladtbam.koi.feature.login.R as LoginR
import io.github.gladtbam.koi.feature.login.ServerSelectScreen
import io.github.gladtbam.koi.feature.player.PlayerActivity
import io.github.gladtbam.koi.feature.settings.R as SettingsR
import kotlinx.coroutines.runBlocking

/** 装在设备上的整个 Koi，连着 [server]。 */
internal class KoiUnderTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private var scenario: ActivityScenario<MainActivity>? = null
    val viewer = Viewer()
    val server = theServer

    init {
        // 跑完会卸载被测的应用，也会登录假服务器：不能是平时用的那份
        check(context.packageName.endsWith(".e2e")) { "只能用 e2e 构建来测，现在是 ${context.packageName}" }
    }

    /** 应用里 [id] 的文字，和界面上的同一种语言。 */
    fun string(@StringRes id: Int): String = AppLanguageSetting.localized(context).getString(id)

    /** 打开 Koi，停在首页，设置都是默认的：前面的测试可能改过。第一次打开时先关掉说明、登录假服务器。 */
    fun open(language: AppLanguage = AppLanguage.SYSTEM, scale: UiScale = UiScale.STANDARD) {
        server.missing.clear()
        server.reports.clear()
        server.reportedMillis.clear()
        server.reportedPaused.clear()
        launch()
        AppLanguageSetting.set(context, language)
        lateinit var settings: PlaybackSettingsRepository
        checkNotNull(scenario).onActivity {
            settings = it.settings
            it.uiScale.set(scale)
        }
        runBlocking { settings.update { PlaybackSettings() } }
        // 语言和界面大小要重新打开才换
        launch()
        val signedIn = { viewer.labels().any { FakeEmbyServer.FILM_NAME in it } }
        val addressLabel = string(LoginR.string.login_address_label)
        // 登录页的焦点先在地址栏上，局域网里找到服务器后在它上面
        val onLoginPage = { viewer.focused().let { addressLabel in it || FakeEmbyServer.SERVER in it } }
        val noticeButton = string(SettingsR.string.startup_notice_continue)
        viewer.waitUntil("首页、说明或者登录页") {
            signedIn() || onLoginPage() || noticeButton in viewer.focused()
        }
        if (noticeButton in viewer.focused()) {
            viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
            viewer.waitUntil("首页或者登录页") { signedIn() || onLoginPage() }
        }
        if (!signedIn()) signIn()
        viewer.waitUntil("首页", signedIn)
    }

    /** 从首页打开那部片，开始播放。 */
    fun playFilm() {
        server.requests.clear()
        viewer.moveTo(FakeEmbyServer.FILM_NAME, KeyEvent.KEYCODE_DPAD_DOWN)
        viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        viewer.waitForFocus(string(DetailR.string.detail_play))
        viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        viewer.waitUntil("播放器读视频") { "GET /Videos/${FakeEmbyServer.FILM}/stream" in server.requests }
        viewer.pause()
        closeKeyHelp()
    }

    /** 不经过详情页，直接播放 [itemId]，要先 [open]。 */
    fun play(itemId: String) {
        checkNotNull(scenario).onActivity { it.startActivity(PlayerActivity.intent(it, PlaybackRequest(itemId))) }
    }

    /** 等画面和字幕都出来。第一次播放时先显示按键说明，关掉它。 */
    fun waitForPicture() = viewer.waitUntil("画面和字幕") {
        closeKeyHelp()
        viewer.screenshot().showsFilm()
    }

    /** 第一次播放时先显示按键说明，按任意键开始。 */
    private fun closeKeyHelp() {
        val keyHelp = string(UiR.string.ui_remote_help_title)
        if (viewer.labels().any { keyHelp in it }) viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    /** 不经过首页，直接显示 [page]，要先 [open]。 */
    fun show(page: @Composable () -> Unit) {
        checkNotNull(scenario).onActivity { activity ->
            activity.setContent { KoiTheme { PointerRoot { page() } } }
        }
        viewer.waitUntil("页面") { viewer.labels().isNotEmpty() }
    }

    /** 显示选择服务器页，选局域网里找到的那台：地址没用过，停在问要不要添加的弹窗上。要先 [open]。 */
    fun chooseFoundServer(onConnected: () -> Unit = {}) {
        show { ServerSelectScreen({ onConnected() }, {}, {}, {}) }
        viewer.waitUntil("局域网里的服务器") { viewer.click(FakeEmbyServer.SERVER) }
        viewer.waitFor(string(LoginR.string.login_new_address_title))
    }

    private fun launch() {
        scenario?.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun signIn() {
        viewer.moveTo(string(LoginR.string.login_address_label), KeyEvent.KEYCODE_DPAD_RIGHT)
        viewer.type(FakeEmbyServer.ADDRESS)
        viewer.moveTo(string(LoginR.string.login_connect), KeyEvent.KEYCODE_DPAD_DOWN)
        viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        viewer.waitForFocus(string(LoginR.string.login_username_label))
        viewer.type(FakeEmbyServer.USER)
        viewer.press(KeyEvent.KEYCODE_DPAD_DOWN)
        viewer.waitForFocus(string(LoginR.string.login_password_label))
        viewer.type(FakeEmbyServer.PASSWORD)
        viewer.moveTo(string(LoginR.string.login_sign_in), KeyEvent.KEYCODE_DPAD_DOWN)
        viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    private companion object {
        /** 端口是固定的，几个测试共用一个。 */
        val theServer by lazy {
            FakeEmbyServer(InstrumentationRegistry.getInstrumentation().context.assets.open("film.mkv").readBytes())
        }
    }
}
