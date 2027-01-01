package io.github.gladtbam.koi

import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.feature.detail.R as DetailR
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 连着真的 Jellyfin 走一遍。别的测试用假服务器，它只会按我们以为的那样回应；这里看真的服务器怎么回应、记下了什么。
 *
 * 要另外给出服务器的地址（测试参数 jellyfin），没给时跳过。CI 由 scripts/start-test-jellyfin.sh 开一个；
 * 影片会真的删掉，所以每次都要新准备的服务器。只单独跑这一个类：别的测试登录的是假服务器。
 */
@RunWith(AndroidJUnit4::class)
class RealJellyfinTest {

    private val address: String? = InstrumentationRegistry.getArguments().getString("jellyfin")
    private val jellyfin by lazy { RealJellyfin(checkNotNull(address)) }
    private val koi by lazy {
        val server = checkNotNull(address)
        KoiUnderTest(TestAccount(server, RealJellyfin.USER, RealJellyfin.PASSWORD, RealJellyfin.FILM))
    }
    private val film by lazy { checkNotNull(jellyfin.film(RealJellyfin.FILM)) { "服务器上没有影片" } }

    @Before
    fun 先看有没有服务器() {
        assumeNotNull(address)
        jellyfin.forgetProgress(film)
    }

    @Test
    fun 登录后播放_画面和字幕都出来_进度记在服务器上() {
        koi.open()
        openFilm(RealJellyfin.FILM)
        koi.viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        koi.waitForPicture()
        waitUntilPlaying("播了几秒") { !it.paused && it.millis > WATCHED_MILLIS }

        koi.viewer.leavePlayer("服务器收到停止播放的报告") { jellyfin.playing() == null }
        val watched = jellyfin.watchedMillis(film)
        assertTrue("服务器记下的位置是 $watched 毫秒", watched in WATCHED_MILLIS..FILM_MILLIS)
    }

    @Test
    fun 删除影片_确认两次后服务器上真的没有了() {
        assertNotNull("影片已经删掉了，要重新准备服务器", jellyfin.film(RealJellyfin.DOOMED))
        koi.open()
        openFilm(RealJellyfin.DOOMED)
        for (button in listOf(
            DetailR.string.detail_delete,
            DetailR.string.detail_delete_continue,
            DetailR.string.detail_delete_confirm,
        )) {
            val text = koi.string(button)
            koi.viewer.waitUntil("按钮“$text”") { koi.viewer.click(text) }
            koi.viewer.pause()
        }
        koi.viewer.waitUntil("服务器删掉影片") { jellyfin.film(RealJellyfin.DOOMED) == null }
        // 自己回到首页，首页上也没有了
        koi.viewer.waitUntil("首页上没有删掉的影片") {
            val labels = koi.viewer.labels()
            labels.any { RealJellyfin.FILM in it } && labels.none { RealJellyfin.DOOMED in it }
        }
    }

    @Test
    fun 服务器重启时写明_恢复后自己好() {
        koi.open()
        koi.viewer.waitUntil("连上服务器的推送") { jellyfin.reachesKoi() }
        jellyfin.restart()
        koi.viewer.waitUntil("服务器停下来") { !jellyfin.isUp() }
        koi.viewer.moveTo(RealJellyfin.FILM, KeyEvent.KEYCODE_DPAD_DOWN)
        koi.viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        koi.viewer.waitFor(koi.string(UiR.string.ui_error_server_restarting))

        // 不按重试，服务器起来以后自己就好了
        koi.viewer.waitUntil("服务器重新启动", RESTART_MILLIS) { jellyfin.isUp() }
        koi.viewer.waitUntil("详情页", RECOVER_MILLIS) {
            koi.string(DetailR.string.detail_play) in koi.viewer.focused()
        }
    }

    @Test
    fun 一起看_跟着另一个成员播放_暂停和跳转() {
        val guest = jellyfin.guest
        // 只从外面发指令，不真的播放，所以组不用等它准备好
        guest.post("/SyncPlay/New", JSONObject().put("GroupName", GROUP))
        try {
            guest.post("/SyncPlay/SetIgnoreWait", JSONObject().put("IgnoreWait", true))
            guest.post(
                "/SyncPlay/SetNewQueue",
                JSONObject().put("PlayingQueue", JSONArray().put(film)).put("PlayingItemPosition", 0)
                    .put("StartPositionTicks", 0),
            )
            koi.open()
            joinGroup()
            koi.waitForPicture()

            guest.post("/SyncPlay/Unpause")
            waitUntilPlaying("跟着开始播放") { it.film == film && !it.paused && it.millis > 0 }
            guest.post("/SyncPlay/Pause")
            waitUntilPlaying("跟着暂停") { it.paused }
            guest.post("/SyncPlay/Seek", JSONObject().put("PositionTicks", SEEK_MILLIS * RealJellyfin.TICKS))
            waitUntilPlaying("跟着跳转") { it.millis in SEEK_MILLIS - NEAR_MILLIS..SEEK_MILLIS + FOLLOW_MILLIS }
            guest.post("/SyncPlay/Unpause")
            waitUntilPlaying("跳转后接着播放") { !it.paused && it.millis > SEEK_MILLIS }
            koi.viewer.leavePlayer("退出播放") { jellyfin.playing() == null }

            // 退出播放后还在组里，面板也还开着
            assertEquals(setOf(RealJellyfin.USER, RealJellyfin.GUEST), jellyfin.groupMembers(GROUP))
            val leave = koi.string(R.string.syncplay_leave)
            koi.viewer.waitUntil("按钮“$leave”") { koi.viewer.click(leave) }
            koi.viewer.waitUntil("离开了组") { jellyfin.groupMembers(GROUP) == setOf(RealJellyfin.GUEST) }
        } finally {
            guest.post("/SyncPlay/Leave")
        }
    }

    /** 从首页打开 [name] 的详情页，焦点在播放按钮上。 */
    private fun openFilm(name: String) {
        koi.viewer.moveTo(name, KeyEvent.KEYCODE_DPAD_DOWN)
        koi.viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        koi.viewer.waitForFocus(koi.string(DetailR.string.detail_play))
    }

    /** 从侧栏打开“一起看”，加入那个组。 */
    private fun joinGroup() {
        val viewer = koi.viewer
        val entry = koi.string(R.string.nav_syncplay)
        viewer.press(KeyEvent.KEYCODE_DPAD_LEFT)
        viewer.waitUntil("侧栏上的“$entry”") { viewer.click(entry) }
        viewer.waitUntil("组“$GROUP”") { viewer.click(GROUP) }
        // 加入后面板留着，播放页盖在它上面
    }

    private fun waitUntilPlaying(what: String, condition: (RealJellyfin.Playing) -> Boolean) {
        var last: RealJellyfin.Playing? = null
        koi.viewer.waitUntil({ "$what（服务器看到的是 $last）" }, PLAYING_MILLIS) {
            SystemClock.sleep(ASK_MILLIS)
            jellyfin.playing().also { last = it }?.let(condition) == true
        }
    }

    private companion object {
        const val GROUP = "测试组"

        /** 影片一分钟。 */
        const val FILM_MILLIS = 60_000L
        const val WATCHED_MILLIS = 3_000L
        const val SEEK_MILLIS = 30_000L
        const val NEAR_MILLIS = 1_000L

        /** 跳转后到服务器收到报告，可能已经又播了一会儿。 */
        const val FOLLOW_MILLIS = 12_000L

        /** 播放中每 10 秒报告一次进度。 */
        const val PLAYING_MILLIS = 30_000L
        const val ASK_MILLIS = 300L
        const val RESTART_MILLIS = 90_000L
        const val RECOVER_MILLIS = 75_000L
    }
}
