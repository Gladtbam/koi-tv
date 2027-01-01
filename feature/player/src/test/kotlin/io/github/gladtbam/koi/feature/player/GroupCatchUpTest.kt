package io.github.gladtbam.koi.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupCatchUpTest {
    private val catchUp = GroupCatchUp()

    @Test
    fun `差得多才追，刚开始播放、刚追过时不追`() {
        assertNull(catchUp.target(70_000, 69_200, duration = null, now = 100_000))
        assertEquals(70_000L, catchUp.target(70_000, 68_800, duration = null, now = 100_000))
        assertNull(catchUp.target(74_000, 74_000, duration = null, now = 104_000))

        catchUp.started(200_000)
        assertNull(catchUp.target(70_000, 71_500, duration = null, now = 204_999))
        assertEquals(70_000L, catchUp.target(70_000, 71_500, duration = null, now = 205_000))
    }

    /** 照播放页的样子每 1.5 秒检查一次，跳一次画面停 [cost] 毫秒。返回跳了几次、最后差多少。 */
    private fun play(seconds: Int, startBehind: Long, cost: (seek: Int) -> Long): Pair<Int, Long> {
        var local = -startBehind
        var busyUntil = 0L
        var seeks = 0
        var now = 0L
        while (now < seconds * 1_000L) {
            now += STEP_MS
            if (now > busyUntil) local += STEP_MS
            if (now % GroupSync.DRIFT_CHECK_INTERVAL_MS == 0L && now > busyUntil) {
                catchUp.target(expected = now, local = local, duration = null, now = now)?.let {
                    local = it
                    busyUntil = now + cost(seeks++)
                }
            }
        }
        return seeks to now - local
    }

    @Test
    fun `跳一次要停很久的设备，第二次就追上了`() {
        for (cost in listOf(300L, 1_200L, 2_500L, 4_500L)) {
            catchUp.reset()
            val (seeks, behind) = play(seconds = 300, startBehind = 3_000) { cost }
            assertTrue("停 $cost 毫秒时跳了 $seeks 次", seeks <= 2)
            assertTrue("停 $cost 毫秒时最后差 $behind", behind in -GroupCatchUp.DRIFT_MS..GroupCatchUp.DRIFT_MS)
        }
    }

    @Test
    fun `每次停多久没有规律、一直追不上时，越跳越少`() {
        // 五分钟里每 6 秒跳一次的话有 50 次
        val (seeks, _) = play(seconds = 300, startBehind = 3_000) { if (it % 2 == 0) 4_000 else 200 }
        assertTrue("跳了 $seeks 次", seeks <= 12)
    }

    @Test
    fun `不跳到结尾，免得让组提前换到下一项`() {
        assertNull(catchUp.target(99_000, 95_000, duration = 99_000, now = 100_000))
        assertEquals(98_000L, catchUp.target(98_000, 95_000, duration = 99_000, now = 100_000))
    }

    private companion object {
        const val STEP_MS = 50L
    }
}
