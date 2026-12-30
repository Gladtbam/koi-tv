package io.github.gladtbam.koi

import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.gladtbam.koi.FakeEmbyServer.Companion.EPISODE_1
import io.github.gladtbam.koi.FakeEmbyServer.Companion.EPISODE_2
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.feature.player.R as PlayerR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

        leave(EPISODE_2)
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
        leave(EPISODE_2)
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
        leave(EPISODE_1)
    }

    @Test
    fun 播放中换解码方式_从原来的位置接着播_暂停着的还停着() {
        koi.open()
        koi.play(EPISODE_1)
        koi.waitForPicture()

        switchDecoding(PlayerR.string.player_video_decoding_software, paused = false)
        viewer.press(KeyEvent.KEYCODE_MEDIA_PAUSE)
        // 按剧记住，最后要换回自动的
        switchDecoding(PlayerR.string.player_video_decoding_auto, paused = true)
        leave(EPISODE_1)
    }

    private fun switchDecoding(@StringRes decoding: Int, paused: Boolean) {
        val before = server.reports.size
        clickButton(PlayerR.string.player_picture)
        val name = koi.string(decoding)
        viewer.waitUntil("“$name”") { viewer.click(name) || false.also { viewer.scrollDown() } }
        viewer.waitUntil("换了播放器") { server.reports.size >= before + 2 }
        assertEquals(listOf("停止 $EPISODE_1", "开始 $EPISODE_1"), server.reports.drop(before))
        val (stoppedAt, startedAt) = server.reportedMillis.drop(before)
        assertTrue("停在 $stoppedAt，从 $startedAt 接着播", stoppedAt > 0 && startedAt - stoppedAt in 0..3_000)
        assertEquals("换好以后暂停着", paused, server.reportedPaused.last())
        viewer.press(KeyEvent.KEYCODE_BACK)
        koi.waitForPicture()
    }

    private fun nextEpisode() = clickButton(PlayerR.string.player_next_episode)

    /** 按控制栏上的 [button]，没显示时先打开控制栏。 */
    private fun clickButton(@StringRes button: Int) {
        val name = koi.string(button)
        viewer.waitUntil("控制栏上的“$name”") {
            viewer.click(name) || false.also { viewer.press(KeyEvent.KEYCODE_MENU) }
        }
    }

    private fun waitForReport(report: String) = viewer.waitUntil("报告“$report”") { report in server.reports }

    /** 退出播放页，报告正在播的 [itemId] 停了。 */
    private fun leave(itemId: String) =
        viewer.leavePlayer("报告“停止 $itemId”") { server.reports.lastOrNull() == "停止 $itemId" }
}
