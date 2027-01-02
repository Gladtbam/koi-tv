package io.github.gladtbam.koi

import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.feature.detail.R as DetailR
import io.github.gladtbam.koi.feature.login.R as LoginR
import io.github.gladtbam.koi.feature.settings.R as SettingsR
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 从登录、浏览到播放走一遍，全用遥控器操作。服务器是假的，见 [FakeEmbyServer]。 */
@RunWith(AndroidJUnit4::class)
class WholeFlowTest {

    private val koi = KoiUnderTest()

    @Test
    fun 登录后从首页打开一部片播放_画面和字幕都出来_退出时报告进度() {
        koi.open()
        val viewer = koi.viewer

        koi.playFilm()
        koi.waitForPicture()
        // 画面出来时，报告可能还在路上
        viewer.waitUntil("开始播放的报告") { "开始 ${FakeEmbyServer.FILM}" in koi.server.reports }

        viewer.leavePlayer(koi.string(DetailR.string.detail_play))
        viewer.waitUntil("停止播放的报告") { "停止 ${FakeEmbyServer.FILM}" in koi.server.reports }
    }

    @Test
    fun 在首页的卡片上按播放键直接播放_在详情页按住返回键回到首页() {
        koi.open()
        val viewer = koi.viewer
        val film = FakeEmbyServer.FILM_NAME
        koi.server.requests.clear()
        viewer.moveTo(film, KeyEvent.KEYCODE_DPAD_DOWN)
        viewer.press(KeyEvent.KEYCODE_MEDIA_PLAY)
        koi.waitForPicture()
        assertFalse(
            "先打开了详情页",
            "GET /Users/${FakeEmbyServer.USER}/Items/${FakeEmbyServer.FILM}/Similar" in koi.server.requests,
        )
        viewer.leavePlayer(film)

        viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        viewer.waitForFocus(koi.string(DetailR.string.detail_play))
        viewer.hold(KeyEvent.KEYCODE_BACK)
        viewer.waitForFocus(film)
        // 松开时没有再返回一次：再返回就要问要不要退出了
        assertFalse(viewer.labels().any { koi.string(R.string.exit_title) in it })
    }

    @Test
    fun 服务器说要重启时写明_恢复后自动重试() {
        koi.server.pushes = true
        try {
            koi.open()
            val viewer = koi.viewer
            viewer.waitUntil("连上服务器的推送", RECONNECT_MILLIS) { koi.server.isPushing }
            koi.server.goDown("ServerRestarting")
            viewer.moveTo(FakeEmbyServer.FILM_NAME, KeyEvent.KEYCODE_DPAD_DOWN)
            viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
            val restarting = koi.string(UiR.string.ui_error_server_restarting)
            viewer.waitUntil("写着“$restarting”") { viewer.labels().any { restarting in it } }

            // 不按重试，自己就好了
            koi.server.comeBack()
            viewer.waitForFocus(koi.string(DetailR.string.detail_play))
        } finally {
            koi.server.pushes = false
        }
    }

    @Test
    fun 局域网里的设备报的是已有的服务器_地址没用过时先问_不添加就留在这一页() {
        koi.open()
        val viewer = koi.viewer
        var connected = false
        koi.chooseFoundServer { connected = true }
        assertTrue("没有写明是哪个地址", viewer.labels().any { FakeEmbyServer.OTHER_ADDRESS in it })

        assertTrue(viewer.click(koi.string(LoginR.string.login_new_address_reject)))
        viewer.waitFor(koi.string(LoginR.string.login_connect))
        assertFalse(connected)

        koi.chooseFoundServer { connected = true }
        assertTrue(viewer.click(koi.string(LoginR.string.login_new_address_found_add)))
        viewer.waitUntil("去登录") { connected }
    }

    @Test
    fun 服务器也在局域网里时问要不要添加_同意后改用局域网地址() {
        koi.open()
        val viewer = koi.viewer
        val outside = koi.askAboutLanAddress()
        assertTrue("没有写明是哪个地址", viewer.labels().any { FakeEmbyServer.OTHER_ADDRESS in it })

        assertTrue(viewer.click(koi.string(SettingsR.string.lan_address_add)))
        viewer.waitUntil("改用局域网地址") { koi.addresses() == listOf(FakeEmbyServer.OTHER_ADDRESS, outside) }
        koi.useAddresses(FakeEmbyServer.ADDRESS)
    }

    private companion object {
        /** 前面的测试都不让 Koi 连推送，它一直连不上时隔 60 秒才再试一次。 */
        const val RECONNECT_MILLIS = 75_000L
    }
}
