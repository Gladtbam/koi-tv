package io.github.gladtbam.koi.core.data.syncplay

import io.github.gladtbam.koi.core.model.ServerClockReading
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerClockTest {

    private var now = Instant.ofEpochMilli(0)
    private val clock = ServerClock { now }

    private fun local(millis: Long): Instant = Instant.ofEpochMilli(millis)

    /** 本地 [sent] 发出，单程 [oneWay]，服务器比本地快 [offset]，处理了 [processing]。 */
    private fun sample(sent: Long, oneWay: Long, offset: Long, processing: Long = 10) {
        val received = sent + oneWay
        val responded = received + processing
        clock.add(
            local(sent),
            ServerClockReading(requestReceived = local(received + offset), responseSent = local(responded + offset)),
            local(responded + oneWay),
        )
    }

    @Test
    fun `按来回的时间算出服务器快多少和单程延迟`() {
        assertFalse(clock.hasSample)
        sample(sent = 0, oneWay = 50, offset = 1_000)

        assertTrue(clock.hasSample)
        assertEquals(1_000, clock.offsetMillis)
        assertEquals(50, clock.pingMillis)
    }

    @Test
    fun `用延迟最小的那次：延迟大的那次算出的差值不准`() {
        sample(sent = 0, oneWay = 400, offset = 1_300)
        sample(sent = 2_000, oneWay = 30, offset = 1_000)
        sample(sent = 4_000, oneWay = 200, offset = 900)

        assertEquals(1_000, clock.offsetMillis)
        assertEquals(30, clock.pingMillis)
    }

    @Test
    fun `只留最近几次，太早的好结果会被挤掉`() {
        sample(sent = 0, oneWay = 5, offset = 2_000)
        repeat(ServerClock.MAX_SAMPLES) { sample(sent = 1_000L * (it + 1), oneWay = 100, offset = 1_000) }

        assertEquals(1_000, clock.offsetMillis)
    }

    @Test
    fun `到服务器的某个时间还有多久`() {
        sample(sent = 0, oneWay = 50, offset = 1_000)
        now = local(10_000)

        assertEquals(local(11_000), clock.serverNow())
        assertEquals(500, clock.millisUntil(local(11_500)))
        assertEquals(-200, clock.millisUntil(local(10_800)))
    }

    @Test
    fun `重新开始量时清掉旧的结果`() {
        sample(sent = 0, oneWay = 50, offset = 1_000)
        clock.reset()

        assertFalse(clock.hasSample)
        assertEquals(0, clock.offsetMillis)
        assertEquals(0, clock.pingMillis)
    }

    @Test
    fun `电视校准了时间，算出来的服务器时间不跟着跳`() {
        var wall = Instant.parse("2020-01-01T00:00:00Z")
        var elapsed = 5_000L
        val steady = ServerClock(ServerClock.steadyTime(wall = { wall }, elapsedRealtime = { elapsed }))
        val server = Instant.parse("2026-12-31T20:00:00Z")
        steady.add(steady.now(), ServerClockReading(server, server), steady.now())
        assertEquals(server, steady.serverNow())

        // 开机几秒后联网校准，往后跳了几年
        wall = Instant.parse("2026-12-31T19:59:58Z")
        elapsed += 10_000
        assertEquals(server.plusSeconds(10), steady.serverNow())
    }
}
