package io.github.gladtbam.koi.core.data.syncplay

import android.os.SystemClock
import io.github.gladtbam.koi.core.model.ServerClockReading
import java.time.Duration
import java.time.Instant
import javax.inject.Inject

/**
 * 服务器时钟和本地时钟的差。和 NTP 一样量：记下请求发出、收到回复的本地时间，加上服务器收到请求、发出回复的时间，
 * 算出时差和来回的延迟。留最近 [MAX_SAMPLES] 次，用延迟最小的一次，它受网络抖动影响最小。
 */
class ServerClock(
    /** 本地时间，和实际的差多少都行，但只能匀速地走。 */
    internal val now: () -> Instant,
) {
    @Inject
    constructor() : this(steadyTime())

    private class Sample(val offsetMillis: Long, val delayMillis: Long)

    private val samples = ArrayDeque<Sample>()

    @get:Synchronized
    val hasSample: Boolean get() = samples.isNotEmpty()

    /** 服务器时间比本地快多少。 */
    @get:Synchronized
    val offsetMillis: Long get() = best()?.offsetMillis ?: 0

    /** 单程延迟，报给服务器，服务器按组里最大的延迟安排开始播放的时间。 */
    @get:Synchronized
    val pingMillis: Long get() = best()?.let { (it.delayMillis + 1) / 2 } ?: 0

    @Synchronized
    fun add(sent: Instant, reading: ServerClockReading, received: Instant) {
        val toServer = millisBetween(sent, reading.requestReceived)
        val fromServer = millisBetween(received, reading.responseSent)
        val offset = (toServer + fromServer) / 2
        val delay =
            (millisBetween(sent, received) - millisBetween(reading.requestReceived, reading.responseSent))
                .coerceAtLeast(0)
        samples.addLast(Sample(offset, delay))
        while (samples.size > MAX_SAMPLES) samples.removeFirst()
    }

    @Synchronized
    fun reset() = samples.clear()

    fun serverNow(): Instant = now().plusMillis(offsetMillis)

    /** 到服务器时间 [serverTime] 还有多久；已经过了是负数。 */
    fun millisUntil(serverTime: Instant): Long = millisBetween(serverNow(), serverTime)

    private fun best(): Sample? = samples.minByOrNull { it.delayMillis }

    companion object {
        const val MAX_SAMPLES = 8

        /**
         * 从 [wall] 现在说的时间起，按开机以来的时间（[elapsedRealtime]）走。电视的时钟播放途中可能校准、被改掉，
         * 直接用它的话，组的进度会跟着跳。
         */
        internal fun steadyTime(
            wall: () -> Instant = Instant::now,
            elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
        ): () -> Instant {
            val start = wall()
            val startedAt = elapsedRealtime()
            return { start.plusMillis(elapsedRealtime() - startedAt) }
        }

        private fun millisBetween(from: Instant, to: Instant): Long = Duration.between(from, to).toMillis()
    }
}
