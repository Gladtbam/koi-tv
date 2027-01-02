package io.github.gladtbam.koi

import android.content.BroadcastReceiver
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import io.github.gladtbam.koi.core.data.AppLanguage
import io.github.gladtbam.koi.core.data.AppLanguageSetting
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.designsystem.PointerRoot
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.UiScale
import io.github.gladtbam.koi.core.ui.LocalPhoneInput
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.feature.detail.R as DetailR
import io.github.gladtbam.koi.feature.login.R as LoginR
import io.github.gladtbam.koi.feature.login.ServerSelectScreen
import io.github.gladtbam.koi.feature.player.PlayerActivity
import io.github.gladtbam.koi.feature.settings.R as SettingsR
import io.github.gladtbam.koi.ui.PhoneInputViewModel
import java.io.File
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** 用来登录的账号；[film] 是首页上看得到的一部片，画面和字幕是 [FilmPicture] 认得的那种。 */
internal class TestAccount(val address: String, val user: String, val password: String, val film: String)

/** 装在设备上的整个 Koi，登录 [account]，默认是假服务器 [server] 上的。 */
internal class KoiUnderTest(
    private val account: TestAccount =
        TestAccount(FakeEmbyServer.ADDRESS, FakeEmbyServer.USER, FakeEmbyServer.PASSWORD, FakeEmbyServer.FILM_NAME),
) {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private var scenario: ActivityScenario<MainActivity>? = null
    private lateinit var settings: PlaybackSettingsRepository
    val viewer = Viewer()
    val server = theServer

    init {
        // 跑完会卸载被测的应用，也会登录假服务器：不能是平时用的那份
        check(context.packageName.endsWith(".e2e")) { "只能用 e2e 构建来测，现在是 ${context.packageName}" }
    }

    /** 应用里 [id] 的文字，和界面上的同一种语言。 */
    fun string(@StringRes id: Int, vararg arguments: Any): String =
        AppLanguageSetting.localized(context).getString(id, *arguments)

    /** 打开 Koi，停在首页，设置都是默认的：前面的测试可能改过。第一次打开时先关掉说明、登录 [account]。 */
    fun open(language: AppLanguage = AppLanguage.SYSTEM, scale: UiScale = UiScale.STANDARD) {
        server.missing.clear()
        server.slowFiles = false
        server.comeBack()
        launch()
        // 前面的测试没跑完时，它的播放页这时才关：等它报告停了再清空，不然会算到这次头上
        fun reported(what: String) = server.reports.count { it.startsWith(what) }
        runCatching { viewer.waitUntil("前一次播放停下来") { reported("开始") <= reported("停止") } }
        server.reports.clear()
        server.reportedMillis.clear()
        server.reportedPaused.clear()
        server.endedSessions.clear()
        server.paused = null
        AppLanguageSetting.set(context, language)
        checkNotNull(scenario).onActivity {
            settings = it.settings
            it.uiScale.set(scale)
        }
        change { PlaybackSettings() }
        // 语言和界面大小要重新打开才换
        launch()
        val signedIn = { viewer.labels().any { account.film in it } }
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
        viewer.waitUntil("首页", condition = signedIn)
    }

    /** 保存着的服务器地址，不含 `/emby`。 */
    fun addresses(): List<String> = runBlocking {
        val app = context.applicationContext as KoiApplication
        app.readySession.get().session.filterNotNull().first().server.allAddresses.map { it.removeSuffix("/emby") }
    }

    /** 服务器用这几个地址，要先 [open]。和登录时存下的一样，都以 `/emby` 结尾。 */
    fun useAddresses(vararg addresses: String) = runBlocking {
        val app = context.applicationContext as KoiApplication
        val server = app.readySession.get().session.filterNotNull().first().server
        app.serverAddresses.get().update(server) { addresses.map { "$it/emby" } }
    }

    /** 改设置，要先 [open]；下次 [open] 时恢复默认。 */
    fun change(transform: (PlaybackSettings) -> PlaybackSettings) = runBlocking { settings.update(transform) }

    /** 按 [key] 截一张图，返回截到的。这个键要先在设置里设成截图。 */
    fun takeScreenshot(key: Int): FilmPicture {
        val folder = File(context.cacheDir, "screenshots")
        folder.deleteRecursively()
        viewer.press(key)
        var picture: Bitmap? = null
        // 文件先写好再改名，但刚列出来时还是可能没写完
        viewer.waitUntil("存下一张截图") {
            picture = folder.listFiles()?.singleOrNull()?.let { BitmapFactory.decodeFile(it.path) }
            picture != null
        }
        return checkNotNull(picture).filmPicture()
    }

    /**
     * 正在播放时拔掉耳机。模拟器插不了耳机，系统的这条广播也不许应用自己发，所以直接交给播放页登记的那个接收器
     * （SoundLossWatcher 的 receiver），从那以后和真的一样。
     */
    fun unplugHeadphones() = instrumentation.runOnMainSync {
        val page = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).single()
        val watcher = checkNotNull(page.read<Lazy<*>>("soundLoss\$delegate").value)
        check(watcher.read<Boolean>("registered")) { "播放页没在听系统的广播" }
        watcher.read<BroadcastReceiver>("receiver").onReceive(page, Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    }

    /** 字段可能在父类里，播放页和投屏页的大多在 VideoActivity。 */
    @Suppress("UNCHECKED_CAST")
    private fun <T> Any.read(field: String): T = generateSequence<Class<*>>(javaClass) { it.superclass }
        .firstNotNullOf { type -> type.declaredFields.find { it.name == field } }
        .apply { isAccessible = true }.get(this) as T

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

    /** 正在缓冲时，等屏幕上出现 [text]。第一次播放时先关掉按键说明。 */
    fun waitForHint(text: String) = viewer.waitUntil("缓冲时写着“$text”") {
        closeKeyHelp()
        viewer.labels().any { text in it }
    }

    /** 等画面和字幕都出来。第一次播放时先显示按键说明，关掉它。 */
    fun waitForPicture() {
        var picture: FilmPicture? = null
        val showsPicture = {
            closeKeyHelp()
            viewer.screenshot().filmPicture().also { picture = it }.isComplete
        }
        viewer.waitUntil({ "画面和字幕（$picture）" }, condition = showsPicture)
        if (keyHelpDone) return
        // 按键说明比画面晚一点出来。以前的一次运行里显示过的话，这次就没有了
        runCatching { viewer.waitUntil("按键说明", KEY_HELP_MILLIS, ::closeKeyHelp) }
        keyHelpDone = true
        viewer.waitUntil({ "画面和字幕（$picture）" }, condition = showsPicture)
    }

    /** 第一次播放时先显示按键说明，按任意键开始。正显示着时关掉它，返回 true。 */
    private fun closeKeyHelp(): Boolean {
        val keyHelp = string(UiR.string.ui_remote_help_title)
        if (viewer.labels().none { keyHelp in it }) return false
        viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        keyHelpDone = true
        return true
    }

    /** 不经过首页，直接显示 [page]，要先 [open]。 */
    fun show(page: @Composable () -> Unit) {
        checkNotNull(scenario).onActivity { activity ->
            activity.setContent {
                val phoneInput: PhoneInputViewModel = hiltViewModel()
                KoiTheme {
                    CompositionLocalProvider(LocalPhoneInput provides phoneInput) { PointerRoot { page() } }
                }
            }
        }
        viewer.waitUntil("页面") { viewer.labels().isNotEmpty() }
    }

    /** 显示选择服务器页，选局域网里找到的那台：地址没用过，停在问要不要添加的弹窗上。要先 [open]。 */
    fun chooseFoundServer(onConnected: () -> Unit = {}) {
        server.isDiscoverable = true
        show { ServerSelectScreen({ onConnected() }, {}, {}, {}, {}) }
        // 前面显示过这一页时，那次已经找完了
        viewer.waitUntil("局域网里的服务器") {
            viewer.click(FakeEmbyServer.SERVER) ||
                false.also { viewer.click(string(LoginR.string.login_discover_again)) }
        }
        viewer.waitFor(string(LoginR.string.login_new_address_title))
        server.isDiscoverable = false
    }

    /**
     * 服务器只有外网地址、又在局域网里找得到：停在问要不要添加的弹窗上，返回那个外网地址。要先 [open]，
     * 用完要 [useAddresses] 改回去。
     */
    fun askAboutLanAddress(): String {
        // 同样的地址问过一次以后隔一天才再问，所以每次都换一个。127 开头的都是这台设备
        val outside = FakeEmbyServer.SECOND_ADDRESS.replace("127.0.0.1", "127.0.0.${++lanQuestions}")
        useAddresses(outside)
        server.isDiscoverable = true
        try {
            launch()
            viewer.waitFor(string(SettingsR.string.lan_address_title))
        } finally {
            server.isDiscoverable = false
        }
        return outside
    }

    private fun launch() {
        scenario?.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun signIn() {
        viewer.moveTo(string(LoginR.string.login_address_label), KeyEvent.KEYCODE_DPAD_RIGHT)
        viewer.type(account.address)
        viewer.moveTo(string(LoginR.string.login_connect), KeyEvent.KEYCODE_DPAD_DOWN)
        viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        viewer.waitForFocus(string(LoginR.string.login_username_label))
        viewer.type(account.user)
        viewer.press(KeyEvent.KEYCODE_DPAD_DOWN)
        viewer.waitForFocus(string(LoginR.string.login_password_label))
        viewer.type(account.password)
        viewer.moveTo(string(LoginR.string.login_sign_in), KeyEvent.KEYCODE_DPAD_DOWN)
        viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    private companion object {
        const val KEY_HELP_MILLIS = 3_000L

        /** 这次运行里按键说明已经显示过，不会再有了。 */
        var keyHelpDone = false

        /** [askAboutLanAddress] 用过的最后一个地址的末位。 */
        var lanQuestions = 1

        /** 端口是固定的，几个测试共用一个。 */
        val theServer by lazy {
            FakeEmbyServer { name ->
                InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { it.readBytes() }
            }
        }
    }
}
