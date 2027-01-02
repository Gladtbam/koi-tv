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
        viewer.waitUntil("手机找到电视") { phone.state != null }
        koi.play(EPISODE_1)
        koi.waitForPicture()

        phone.cast()
        waitForState("PLAYING")
        koi.waitForPicture()
        viewer.waitUntil("停止播放的报告") { "停止 $EPISODE_1" in server.reports }
        assertEquals(listOf("开始 $EPISODE_1", "停止 $EPISODE_1"), server.reports)

        // 指令一收到，电视说的状态就先改了；播放器真的照做了没有，要过一会儿再看
        phone.call("Pause")
        Thread.sleep(PLAYER_ACTS_MILLIS)
        val pausedAt = phone.position
        Thread.sleep(PLAYER_ACTS_MILLIS)
        assertEquals("PAUSED_PLAYBACK 停在 $pausedAt", "${phone.state} 停在 ${phone.position}")
        phone.call("Seek", "Unit" to "REL_TIME", "Target" to "0:00:30")
        phone.call("Play", "Speed" to "1")
        viewer.waitUntil("从 30 秒接着播了几秒") { phone.position.orEmpty() in "00:00:33".."00:00:50" }
        koi.waitForPicture()

        koi.unplugHeadphones()
        waitForState("PAUSED_PLAYBACK")

        phone.call("Stop")
        viewer.waitUntil("回到首页") { viewer.labels().any { FakeEmbyServer.FILM_NAME in it } }
        assertEquals("投来的不向服务器报告", 2, server.reports.size)
    }

    private companion object {
        /** 播放页照指令做完就报告实际的情况，用不了这么久。 */
        const val PLAYER_ACTS_MILLIS = 1_500L
    }

    private fun waitForState(state: String) = viewer.waitUntil("手机上显示 $state") { phone.state == state }
}
