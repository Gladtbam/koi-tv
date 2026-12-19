package io.github.gladtbam.koi.feature.player

import org.junit.Assert.assertEquals
import org.junit.Test

class OsdTimeTest {

    @Test
    fun `剩余时间是片长减去当前位置`() {
        assertEquals(600_000L, OsdTime.remainingMillis(positionMillis = 840_000, durationMillis = 1_440_000))
    }

    @Test
    fun `位置超过片长时剩余时间为零`() {
        assertEquals(0L, OsdTime.remainingMillis(positionMillis = 1_500_000, durationMillis = 1_440_000))
    }

    @Test
    fun `正常速度下结束时间是现在加上剩余时间`() {
        assertEquals(1_600_000L, OsdTime.endsAtMillis(nowMillis = 1_000_000, remainingMillis = 600_000))
    }

    @Test
    fun `倍速播放时结束得更早`() {
        assertEquals(1_300_000L, OsdTime.endsAtMillis(nowMillis = 1_000_000, remainingMillis = 600_000, speed = 2f))
    }

    @Test
    fun `剩余时间为负时按零算`() {
        assertEquals(1_000_000L, OsdTime.endsAtMillis(nowMillis = 1_000_000, remainingMillis = -5_000))
    }
}
