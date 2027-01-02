package io.github.gladtbam.koi

import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.gladtbam.koi.FakeEmbyServer.Companion.EPISODE_1
import io.github.gladtbam.koi.FakeEmbyServer.Companion.EPISODE_2
import io.github.gladtbam.koi.core.model.RemoteAction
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

        val panel = UiR.string.ui_control_picture
        switchSource(panel, koi.string(UiR.string.ui_video_decoding_software), paused = false)
        viewer.press(KeyEvent.KEYCODE_MEDIA_PAUSE)
        // 按剧记住，最后要换回自动的
        switchSource(panel, koi.string(UiR.string.ui_video_decoding_auto), paused = true)
        leave(EPISODE_1)
    }

    @Test
    fun 换低画质由服务器转码_字幕照样有_换回原画时服务器知道转码不用了() {
        koi.open()
        koi.play(EPISODE_1)
        koi.waitForPicture()
        server.requests.clear()

        val panel = UiR.string.ui_control_quality
        switchSource(panel, koi.string(UiR.string.ui_quality_limit, 720, "3"), paused = false)
        assertTrue("GET ${FakeEmbyServer.TRANSCODE_PATH}" in server.requests)
        assertFalse(FakeEmbyServer.TRANSCODE_SESSION in server.endedSessions)

        switchSource(panel, koi.string(UiR.string.ui_quality_auto), paused = false)
        assertTrue("${server.endedSessions}", FakeEmbyServer.TRANSCODE_SESSION in server.endedSessions)
        leave(EPISODE_1)
    }

    @Test
    fun 截图连同字幕_设成不带或者用不带字幕的键时只有画面() {
        koi.open()
        val shot = KeyEvent.KEYCODE_PROG_RED
        val clean = KeyEvent.KEYCODE_PROG_GREEN
        koi.change {
            it.withRemoteKeyAction(listOf(shot), RemoteAction.SCREENSHOT)
                .withRemoteKeyAction(listOf(clean), RemoteAction.SCREENSHOT_WITHOUT_SUBTITLES)
        }
        koi.play(EPISODE_1)
        koi.waitForPicture()

        koi.takeScreenshot(shot).let { assertTrue("$it", it.isComplete) }
        koi.takeScreenshot(clean).let { assertTrue("$it", it.isVideoOnly) }
        koi.change { it.copy(screenshotSubtitles = false) }
        koi.takeScreenshot(shot).let { assertTrue("$it", it.isVideoOnly) }
        leave(EPISODE_1)
    }

    @Test
    fun 耳机断开时暂停并提示_按播放键接着播() {
        koi.open()
        koi.play(EPISODE_1)
        koi.waitForPicture()

        koi.unplugHeadphones()
        viewer.waitFor(koi.string(PlayerR.string.player_headphones_disconnected))
        viewer.waitUntil("报告暂停着") { server.paused == true }

        viewer.press(KeyEvent.KEYCODE_MEDIA_PLAY)
        viewer.waitUntil("报告接着播") { server.paused == false }
        leave(EPISODE_1)
    }

    @Test
    fun 服务器给得慢时写明不是网速的问题_恢复后照常播放() {
        koi.open()
        server.slowFiles = true
        koi.play(EPISODE_1)
        koi.waitForHint(koi.string(PlayerR.string.player_stall_server, "").substringBefore('('))

        server.slowFiles = false
        koi.waitForPicture()
        leave(EPISODE_1)
    }

    @Test
    fun 正在用的地址断了_播放和页面都换到另一个地址() {
        koi.open()
        koi.useAddresses(FakeEmbyServer.ADDRESS, FakeEmbyServer.SECOND_ADDRESS)
        try {
            server.secondRequests.clear()
            // 给得慢，断的时候一定还没读完
            server.slowFiles = true
            koi.play(EPISODE_1)
            koi.waitForHint(koi.string(PlayerR.string.player_stall_server, "").substringBefore('('))
            // 选地址时两个都问过，问第二个的那次可能清空以后才到
            assertEquals(emptyList<String>(), server.secondRequests.filter { it != "GET /System/Info/Public" })

            server.slowFiles = false
            server.streamStarts.clear()
            server.loseFirstAddress()
            koi.waitForPicture()
            assertTrue("GET /Videos/$EPISODE_1/stream" in server.secondRequests)
            assertTrue("从头读的：${server.streamStarts}", server.streamStarts.first() > 0)
            leave(EPISODE_1)
            assertEquals(
                "报告没有发到第二个地址",
                "POST /Sessions/Playing/Stopped",
                server.secondRequests.last { "/Playing" in it },
            )
        } finally {
            server.comeBack()
            koi.useAddresses(FakeEmbyServer.ADDRESS)
        }
    }

    /** 在播放页的 [panel] 里选 [name]，要换一个播放器：从原来的位置接着播，[paused] 时还停着。 */
    private fun switchSource(@StringRes panel: Int, name: String, paused: Boolean) {
        val before = server.reports.size
        clickButton(panel)
        viewer.waitUntil("“$name”") { viewer.click(name) || false.also { viewer.scrollDown() } }
        viewer.waitUntil("换了播放器") { server.reports.size >= before + 2 }
        assertEquals(listOf("停止 $EPISODE_1", "开始 $EPISODE_1"), server.reports.drop(before))
        val (stoppedAt, startedAt) = server.reportedMillis.drop(before)
        assertTrue("停在 $stoppedAt，从 $startedAt 接着播", stoppedAt > 0 && startedAt - stoppedAt in -100..3_000)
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
