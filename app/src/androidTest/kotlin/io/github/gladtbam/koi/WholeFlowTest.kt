package io.github.gladtbam.koi

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.gladtbam.koi.feature.detail.R as DetailR
import io.github.gladtbam.koi.feature.login.R as LoginR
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
        viewer.waitUntil("画面和字幕") { viewer.screenshot().let { it.share(GREEN) > 0.5f && it.share(MAGENTA) > 0.01f } }
        assertTrue("没有报告开始播放", "POST /Sessions/Playing" in koi.server.requests)

        viewer.leavePlayer(koi.string(DetailR.string.detail_play))
        viewer.waitUntil("停止播放的报告") { koi.server.stopped != null }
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

    /** 画面里接近 [color] 的占多少，隔几个像素看一个。 */
    private fun Bitmap.share(color: Int): Float {
        val software = copy(Bitmap.Config.ARGB_8888, false)
        var matching = 0
        var total = 0
        for (y in 0 until software.height step STEP) {
            for (x in 0 until software.width step STEP) {
                total++
                if (software.getPixel(x, y).isCloseTo(color)) matching++
            }
        }
        return matching / total.toFloat()
    }

    /** 视频解码出来的颜色有一点偏差。 */
    private fun Int.isCloseTo(color: Int): Boolean = listOf(Color::red, Color::green, Color::blue)
        .all { channel -> kotlin.math.abs(channel(this) - channel(color)) < TOLERANCE }

    private companion object {
        val GREEN = Color.rgb(0, 160, 0)
        val MAGENTA = Color.rgb(255, 0, 255)
        const val TOLERANCE = 40
        const val STEP = 8
    }
}
