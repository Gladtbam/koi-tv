package io.github.gladtbam.koi.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WifiLinkTest {
    private fun link(dbm: Int = -50, mhz: Int = 5_180, receive: Int = 866, link: Int = 780) =
        WifiLink.of(dbm, mhz, receive, link)

    @Test
    fun `频段按频率分`() {
        val bands = listOf(2_412, 2_484, 5_180, 5_885, 5_955, 7_115, 0, -1, 60_480).map { link(mhz = it).band?.label }
        assertEquals(
            listOf("2.4 GHz", "2.4 GHz", "5 GHz", "5 GHz", "6 GHz", "6 GHz", null, null, null),
            bands,
        )
    }

    @Test
    fun `系统不知道时给的数不当真`() {
        // 没连上、没有权限时是 -127，有的盒子是 0
        for (unknown in listOf(-127, 0, Int.MIN_VALUE, Int.MAX_VALUE)) assertNull(link(dbm = unknown).signal)
        assertEquals(866, link().megabitsPerSecond)
        assertEquals(780, link(receive = -1).megabitsPerSecond)
        assertNull(link(receive = -1, link = -1).megabitsPerSecond)
    }

    @Test
    fun `信号弱先说挪近，信号好时才说换频段`() {
        assertEquals(WifiAdvice.GET_CLOSER, link(dbm = -71, mhz = 2_412).advice)
        assertEquals(WifiAdvice.GET_CLOSER, link(dbm = -80).advice)
        assertEquals(WifiAdvice.USE_5_GHZ, link(dbm = -55, mhz = 2_412).advice)
        assertNull(link(dbm = -70).advice)
        assertNull(link(dbm = -127, mhz = 0).advice)
        assertEquals(WifiSignal.FAIR, link(dbm = -61).signal)
        assertEquals(WifiSignal.STRONG, link(dbm = -60).signal)
    }
}
