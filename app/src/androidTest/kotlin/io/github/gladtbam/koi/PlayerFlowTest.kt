package io.github.gladtbam.koi

import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.gladtbam.koi.FakeEmbyServer.Companion.EPISODE_1
import io.github.gladtbam.koi.FakeEmbyServer.Companion.EPISODE_2
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.feature.player.R as PlayerR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** 播放页怎么加载、换集、出错后重试，从界面和服务器收到的报告看。 */
@RunWith(AndroidJUnit4::class)
class PlayerFlowTest {

    private val koi = KoiUnderTest()
    private val viewer = koi.viewer
    private val server = koi.server

    @Test
    fun 换到下一集_先报告这一集停了再开始下一集() {
        koi.open()
        koi.play(EPISODE_1)
        koi.waitForPicture()

        nextEpisode()
        waitForReport("开始 $EPISODE_2")
        koi.waitForPicture()
        assertEquals(listOf("开始 $EPISODE_1", "停止 $EPISODE_1", "开始 $EPISODE_2"), server.reports)

        leave()
        waitForReport("停止 $EPISODE_2")
    }

    @Test
    fun 下一集读不到时停在错误页_重试后播的是下一集() {
        koi.open()
        server.missing += "/Users/${FakeEmbyServer.USER}/Items/$EPISODE_2"
        koi.play(EPISODE_1)
        koi.waitForPicture()

        nextEpisode()
        viewer.waitForFocus(koi.string(UiR.string.ui_retry))
        waitForReport("停止 $EPISODE_1")

        server.missing.clear()
        viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForReport("开始 $EPISODE_2")
        koi.waitForPicture()
        leave()
    }

    @Test
    fun 读不了视频时停在错误页_重试后播起来() {
        koi.open()
        server.missing += "/Videos/$EPISODE_1/stream"
        koi.play(EPISODE_1)
        viewer.waitForFocus(koi.string(UiR.string.ui_retry))
        assertFalse("还没播起来就报告了", "开始 $EPISODE_1" in server.reports)

        server.missing.clear()
        viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        koi.waitForPicture()
        waitForReport("开始 $EPISODE_1")
        leave()
        waitForReport("停止 $EPISODE_1")
    }

    private fun nextEpisode() {
        val button = koi.string(PlayerR.string.player_next_episode)
        viewer.waitUntil("控制栏上的“$button”") {
            viewer.click(button) || false.also { viewer.press(KeyEvent.KEYCODE_MENU) }
        }
    }

    private fun waitForReport(report: String) = viewer.waitUntil("报告“$report”") { report in server.reports }

    /** 回到首页。 */
    private fun leave() = viewer.leavePlayer(FakeEmbyServer.FILM_NAME)
}
