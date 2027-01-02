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
        assertEquals(WifiAdvice.GET_CLOSER, link(dbm = -71, mhz = 2_412).advice(20_000_000))
        assertEquals(WifiAdvice.GET_CLOSER, link(dbm = -80).advice(null))
        assertEquals(WifiAdvice.USE_5_GHZ, link(dbm = -55, mhz = 2_412, receive = 72).advice(20_000_000))
        assertNull(link(dbm = -70).advice(20_000_000))
        assertNull(link(dbm = -127, mhz = 0).advice(20_000_000))
        assertEquals(WifiSignal.FAIR, link(dbm = -61).signal)
        assertEquals(WifiSignal.STRONG, link(dbm = -60).signal)
    }

    @Test
    fun `慢在别处时不说换频段`() {
        val good = link(dbm = -50, mhz = 2_437, receive = 144)
        // 外网的线路只有这么快，没连上
        assertNull(good.advice(4_000_000))
        assertNull(good.advice(null))
        assertEquals(WifiAdvice.USE_5_GHZ, good.advice(36_000_000))
        // 不知道速率时照说
        assertEquals(WifiAdvice.USE_5_GHZ, link(dbm = -50, mhz = 2_437, receive = -1, link = -1).advice(4_000_000))
    }
}
