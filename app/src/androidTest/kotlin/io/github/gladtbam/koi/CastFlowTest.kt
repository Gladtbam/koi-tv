package io.github.gladtbam.koi

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.gladtbam.koi.FakeEmbyServer.Companion.EPISODE_1
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** 从手机投视频过来，从手机上看到的和屏幕上显示的看。 */
@RunWith(AndroidJUnit4::class)
class CastFlowTest {

    private val koi = KoiUnderTest()
    private val viewer = koi.viewer
    private val server = koi.server
    private val phone = CastingPhone()

    @Test
    fun 正在播时投来视频_先停下报告进度_投来的听手机的() {
        koi.open()
        koi.change { it.copy(castReceiver = true) }
        viewer.waitUntil("手机找到电视") { phone.findsTv() }
        koi.play(EPISODE_1)
        koi.waitForPicture()

        phone.cast()
        waitForState("PLAYING")
        koi.waitForPicture()
        assertEquals(listOf("开始 $EPISODE_1", "停止 $EPISODE_1"), server.reports)

        phone.call("Pause")
        waitForState("PAUSED_PLAYBACK")
        phone.call("Seek", "Unit" to "REL_TIME", "Target" to "0:00:30")
        phone.call("Play", "Speed" to "1")
        waitForState("PLAYING")
        viewer.waitUntil("从 30 秒接着播") { phone.position in "00:00:30".."00:00:59" }
        koi.waitForPicture()

        koi.unplugHeadphones()
        waitForState("PAUSED_PLAYBACK")

        phone.call("Stop")
        viewer.waitUntil("回到首页") { viewer.labels().any { FakeEmbyServer.FILM_NAME in it } }
        assertEquals("投来的不向服务器报告", 2, server.reports.size)
    }

    private fun waitForState(state: String) = viewer.waitUntil("手机上显示 $state") { phone.state == state }
}
