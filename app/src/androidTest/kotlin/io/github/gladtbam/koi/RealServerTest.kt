package io.github.gladtbam.koi

import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.feature.detail.R as DetailR
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Before
import org.junit.Test

/**
 * 连着真的服务器走一遍。别的测试用假服务器，它只会按我们以为的那样回应；这里看真的服务器怎么回应、记下了什么。
 *
 * 要另外给出服务器的地址（测试参数 [argument]），没给时跳过。CI 由 scripts/start-test-server.sh 开一个；
 * 影片会真的删掉，所以每次都要新准备的服务器。只单独跑一个类：别的测试登录的是假服务器。
 */
abstract class RealServerTest internal constructor(argument: String, connect: (String) -> RealServer) {

    private val address: String? = InstrumentationRegistry.getArguments().getString(argument)
    internal val server by lazy { connect(checkNotNull(address)) }
    internal val koi by lazy {
        KoiUnderTest(TestAccount(server.address, RealServer.USER, RealServer.PASSWORD, RealServer.FILM))
    }
    internal val film by lazy { checkNotNull(server.film(RealServer.FILM)) { "服务器上没有影片" } }

    @Before
    fun 先看有没有服务器() {
        // 单独选了这个类却没给地址，是 CI 里写漏了，跳过的话看着像通过了
        val chosen = InstrumentationRegistry.getArguments().getString("class").orEmpty()
        if (javaClass.name in chosen) assertNotNull("没有给出服务器的地址", address)
        assumeNotNull(address)
        server.forgetProgress(film)
    }

    @Test
    fun 登录后播放_画面和字幕都出来_进度记在服务器上() {
        koi.open()
        openFilm(RealServer.FILM)
        koi.viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        koi.waitForPicture()
        waitUntilPlaying("播了几秒") { !it.paused && it.millis > WATCHED_MILLIS }

        koi.viewer.leavePlayer("服务器收到停止播放的报告") { server.playing() == null }
        val watched = server.watchedMillis(film)
        assertTrue("服务器记下的位置是 $watched 毫秒", watched in WATCHED_MILLIS..FILM_MILLIS)
    }

    @Test
    fun 删除影片_确认两次后服务器上真的没有了() {
        assertNotNull("影片已经删掉了，要重新准备服务器", server.film(RealServer.DOOMED))
        koi.open()
        openFilm(RealServer.DOOMED)
        for (button in listOf(
            DetailR.string.detail_delete,
            DetailR.string.detail_delete_continue,
            DetailR.string.detail_delete_confirm,
        )) {
            val text = koi.string(button)
            koi.viewer.waitUntil("按钮“$text”") { koi.viewer.click(text) }
            koi.viewer.pause()
        }
        koi.viewer.waitUntil("服务器删掉影片") { server.film(RealServer.DOOMED) == null }
        // 自己回到首页，首页上也没有了
        koi.viewer.waitUntil("首页上没有删掉的影片") {
            val labels = koi.viewer.labels()
            labels.any { RealServer.FILM in it } && labels.none { RealServer.DOOMED in it }
        }
    }

    @Test
    fun 服务器重启时写明_恢复后自己好() {
        koi.open()
        koi.viewer.waitUntil("连上服务器的推送") { server.reachesKoi() }
        // 先把焦点移过去：Emby 几秒就重启好了，停下以后再移可能来不及
        koi.viewer.moveTo(RealServer.FILM, KeyEvent.KEYCODE_DPAD_DOWN)
        server.restart()
        koi.viewer.waitUntil("服务器停下来") { !server.isUp() }
        koi.viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        koi.viewer.waitFor(koi.string(UiR.string.ui_error_server_restarting))

        // 不按重试，服务器起来以后自己就好了
        koi.viewer.waitUntil("服务器重新启动", RESTART_MILLIS) { server.isUp() }
        koi.viewer.waitUntil("详情页", RECOVER_MILLIS) {
            koi.string(DetailR.string.detail_play) in koi.viewer.focused()
        }
    }

    /** 从首页打开 [name] 的详情页，焦点在播放按钮上。 */
    private fun openFilm(name: String) {
        koi.viewer.moveTo(name, KeyEvent.KEYCODE_DPAD_DOWN)
        koi.viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        koi.viewer.waitForFocus(koi.string(DetailR.string.detail_play))
    }

    internal fun waitUntilPlaying(what: String, condition: (RealServer.Playing) -> Boolean) {
        var last: RealServer.Playing? = null
        koi.viewer.waitUntil({ "$what（服务器看到的是 $last）" }, PLAYING_MILLIS) {
            SystemClock.sleep(ASK_MILLIS)
            server.playing().also { last = it }?.let(condition) == true
        }
    }

    private companion object {
        /** 影片一分钟。 */
        const val FILM_MILLIS = 60_000L
        const val WATCHED_MILLIS = 3_000L

        /** 播放中每 10 秒报告一次进度。 */
        const val PLAYING_MILLIS = 30_000L
        const val ASK_MILLIS = 300L
        const val RESTART_MILLIS = 90_000L
        const val RECOVER_MILLIS = 75_000L
    }
}
