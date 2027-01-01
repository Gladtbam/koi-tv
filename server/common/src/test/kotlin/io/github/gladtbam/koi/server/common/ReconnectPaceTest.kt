package io.github.gladtbam.koi.server.common

import org.junit.Assert.assertEquals
import org.junit.Test

class ReconnectPaceTest {
    private var now = 0L
    private val pace = ReconnectPace(2_000) { now }

    /** 连上 [lasted] 毫秒后断开，返回隔多久再连。 */
    private fun drop(lasted: Long = 0): Long {
        pace.onConnecting()
        now += lasted
        return pace.nextDelay().also { now += it }
    }

    @Test
    fun `一直连不上时越隔越久，最多一分钟`() {
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L), List(7) { drop() })
    }

    @Test
    fun `连上过一阵再断开的，从头算起`() {
        repeat(4) { drop() }
        assertEquals(32_000L, drop(lasted = 59_000))
        assertEquals(2_000L, drop(lasted = 60_000))
        assertEquals(4_000L, drop())
    }

    @Test
    fun `好好连着突然断开的，几分钟里很快再连，过后越隔越久`() {
        val dropped = drop(lasted = 60_000).let { now - it }
        assertEquals(listOf(4_000L, 5_000L, 5_000L), List(3) { drop() })
        while (now - dropped < 5 * 60_000L) assertEquals(5_000L, drop())
        assertEquals(listOf(10_000L, 20_000L, 40_000L, 60_000L, 60_000L), List(6) { drop() }.takeLast(5))
    }

    @Test
    fun `服务器说过要重启时，几分钟里都很快再连，过后越隔越久`() {
        repeat(5) { drop() }
        pace.onGoingDown()
        val started = now
        while (now - started < 5 * 60_000L) assertEquals(2_000L, drop(lasted = 500))
        assertEquals(listOf(2_000L, 4_000L, 8_000L), List(3) { drop() })
    }
}
