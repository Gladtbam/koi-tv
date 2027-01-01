package io.github.gladtbam.koi.player.engine

import androidx.media3.exoplayer.DefaultLoadControl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RebufferPatienceTest {
    private var time = 100_000L
    private val patience = RebufferPatience { time }

    private fun isEnough(ahead: Long, isLoading: Boolean = true, toStorage: Boolean = false) =
        patience.isEnough(ahead, isLoading, toStorage)

    @Test
    fun `偶尔卡一下的和以前一样`() {
        assertEquals(
            DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS.toLong(),
            RebufferPatience.USUAL_MS,
        )
        repeat(3) {
            patience.onStalled()
            assertFalse(patience.isLonger)
            assertEquals(RebufferPatience.USUAL_MS, patience.neededMillis)
            time += RebufferPatience.RECENT_MS + 1
        }
    }

    @Test
    fun `连着卡住时一次比一次多攒`() {
        val needed = List(4) {
            patience.onStalled()
            time += 60_000
            patience.neededMillis
        }
        assertEquals(listOf(2_000L, 10_000L, 30_000L, 30_000L), needed)
        // 好好放了一阵，又从头算
        time += RebufferPatience.RECENT_MS
        patience.onStalled()
        assertFalse(patience.isLonger)
    }

    @Test
    fun `攒够了才接着放`() {
        repeat(2) { patience.onStalled() }
        assertFalse(isEnough(9_900))
        assertTrue(isEnough(10_000))
    }

    @Test
    fun `收得太慢时最多等一分钟`() {
        repeat(3) { patience.onStalled() }
        time += RebufferPatience.MAX_WAIT_MS - 1
        assertFalse(isEnough(4_000))
        time += 1
        assertTrue(isEnough(4_000))
    }

    @Test
    fun `内存满了就不等了，还在往存储空间里下载的接着等`() {
        repeat(3) { patience.onStalled() }
        assertFalse(isEnough(8_000, isLoading = true))
        assertTrue(isEnough(8_000, isLoading = false))

        assertFalse(isEnough(9_000, isLoading = false, toStorage = true))
        time += 2_000
        assertFalse(isEnough(12_000, isLoading = false, toStorage = true))
        time += 2_900
        assertFalse(isEnough(12_000, isLoading = false, toStorage = true))
        time += 200
        assertTrue("连接断了", isEnough(12_000, isLoading = false, toStorage = true))
    }

    @Test
    fun `进度不会倒退，到一分钟时也差不多满了`() {
        repeat(3) { patience.onStalled() }
        val shown = (0..59).map {
            patience.percent(aheadMillis = it * 100L).also { time += 1_000 }
        }
        assertEquals(shown.sorted(), shown)
        assertEquals(0, shown.first())
        assertTrue("${shown.last()}", shown.last() >= 95)
        assertEquals(99, patience.percent(60_000))
        assertEquals(0, RebufferPatience { time }.apply { onStalled() }.percent(-300))
    }

    private val hold = PlaybackHold()
    private var ahead = 0L
    private var isLoading = true
    private var reconnecting = false
    private val longer = LongerRebuffer(patience, hold, { ahead }, { isLoading }, { false }, { reconnecting })

    @Test
    fun `第一次卡住不拦着，连着卡住才拦，攒够了放开`() {
        assertFalse(longer.onStalled())
        assertFalse(hold.isOn)
        time += 60_000
        assertTrue(longer.onStalled())
        assertTrue(hold.isOn && !hold.isPlayable)
        ahead = 3_000
        assertTrue(longer.stillWaits())
        assertTrue("平时这样就接着放了", hold.isPlayable)
        ahead = 10_000
        assertFalse(longer.stillWaits())
        assertFalse(hold.isOn)
    }

    @Test
    fun `等满一分钟、内存满了、别处放开了都不再拦`() {
        longer.onStalled()
        longer.onStalled()
        time += RebufferPatience.MAX_WAIT_MS
        assertFalse(longer.stillWaits())
        assertFalse(hold.isOn)

        longer.onStalled()
        assertTrue(longer.stillWaits())
        isLoading = false
        assertFalse(longer.stillWaits())
        assertFalse(hold.isOn)

        // 跳转了、出错了：由别人放开
        longer.onStalled()
        hold.isOn = false
        assertFalse(longer.stillWaits())
    }

    @Test
    fun `连接断了时，攒够平时要的就先放，不干等一分钟`() {
        repeat(3) { longer.onStalled() }
        ahead = 12_000
        assertTrue(longer.stillWaits())
        time += RebufferPatience.STUCK_MS
        assertTrue("只是一时没有数据", longer.stillWaits())
        reconnecting = true
        assertFalse(longer.stillWaits())

        longer.onStalled()
        ahead = 500
        assertTrue(longer.stillWaits())
        time += RebufferPatience.STUCK_MS
        assertTrue("不够平时要的，放了也马上停", longer.stillWaits())
    }
}
