package io.github.gladtbam.koi

import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** 见 [RealServerTest]，测试参数是 jellyfin。一起看只有 Jellyfin 有。 */
@RunWith(AndroidJUnit4::class)
class RealJellyfinTest : RealServerTest("jellyfin", ::RealJellyfin) {

    private val jellyfin get() = server as RealJellyfin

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
            guest.post("/SyncPlay/Seek", JSONObject().put("PositionTicks", SEEK_MILLIS * RealServer.TICKS))
            waitUntilPlaying("跟着跳转") { it.millis in SEEK_MILLIS - NEAR_MILLIS..SEEK_MILLIS + FOLLOW_MILLIS }
            guest.post("/SyncPlay/Unpause")
            waitUntilPlaying("跳转后接着播放") { !it.paused && it.millis > SEEK_MILLIS }
            koi.viewer.leavePlayer("退出播放") { jellyfin.playing() == null }

            // 退出播放后还在组里，面板也还开着
            assertEquals(setOf(RealServer.USER, RealServer.GUEST), jellyfin.groupMembers(GROUP))
            val leave = koi.string(R.string.syncplay_leave)
            koi.viewer.waitUntil("按钮“$leave”") { koi.viewer.click(leave) }
            koi.viewer.waitUntil("离开了组") { jellyfin.groupMembers(GROUP) == setOf(RealServer.GUEST) }
        } finally {
            guest.post("/SyncPlay/Leave")
        }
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

    private companion object {
        const val GROUP = "测试组"
        const val SEEK_MILLIS = 30_000L
        const val NEAR_MILLIS = 1_000L

        /** 跳转后到服务器收到报告，可能已经又播了一会儿。 */
        const val FOLLOW_MILLIS = 12_000L
    }
}
