package io.github.gladtbam.koi.player.engine

import android.os.SystemClock

/**
 * 从网络下载的速度：[bytesPerSecond] 是最近 [WINDOW_MS] 里的，缓冲时用；[whileDownloading] 不算停着不下载的时候，平时用。
 * [add] 在读取线程上调用，[onWanted] 在播放线程上，其余在主线程上。
 */
internal class DownloadSpeed(private val now: () -> Long = SystemClock::elapsedRealtime) {
    /** 每格 [SLOT_MS] 收到的字节，按时间轮着用。 */
    private val bytes = LongArray(SLOTS)
    private val slots = LongArray(SLOTS) { -1 }
    private var startedAt = now()

    /** [startedAt] 以来收到的字节。 */
    private var received = 0L

    /** 播放器现在要不要数据：缓冲满了就不要，放掉一些再要。 */
    private var wanted = true

    /** 正在下载的这一段和以前的几段，新的在后面。 */
    private var stretch = Stretch(startedAt)
    private val earlier = ArrayDeque<Stretch>()

    /** 连着下载的一段时间。 */
    private class Stretch(val from: Long) {
        var to = from
        var bytes = 0L
        val millis get() = to - from
    }

    @Synchronized
    fun onWanted(wanted: Boolean) {
        if (wanted && !this.wanted) begin(now())
        this.wanted = wanted
    }

    private fun begin(time: Long) {
        if (stretch.bytes > 0) earlier += stretch
        stretch = Stretch(time)
        while (earlier.size > MAX_STRETCHES) earlier.removeFirst()
    }

    /**
     * 下载时有多快。缓冲满了以后每隔一会儿才下载一小段，按整段时间平均只会得到影片的码率，看起来像是网速很慢。
     * 很久没有下载时为 null。
     */
    @Synchronized
    fun whileDownloading(): Long? {
        val time = now()
        // 要数据却没有收到，也是慢
        if (wanted) stretch.to = time
        if (stretch.millis >= WINDOW_MS && time - stretch.to < SLOT_MS) return bytesPerSecond()
        var bytes = 0L
        var millis = 0L
        for (one in listOf(stretch) + earlier.reversed()) {
            if (millis >= WINDOW_MS || time - one.to > RECENT_MS) break
            bytes += one.bytes
            millis += one.millis
        }
        return if (bytes == 0L && millis < SLOT_MS) null else bytes * 1000 / millis.coerceAtLeast(1)
    }

    @Synchronized
    fun add(count: Int) {
        val time = now()
        // 播放器不要了还在下载的，是往存储空间里攒
        if (!wanted && time - stretch.to > SLOT_MS) begin(time)
        stretch.bytes += count
        stretch.to = time
        val slot = time / SLOT_MS
        val index = (slot % SLOTS).toInt()
        if (slots[index] != slot) {
            slots[index] = slot
            bytes[index] = 0
        }
        bytes[index] += count.toLong()
        received += count
    }

    /** 从现在开始量，之前的不算。 */
    @Synchronized
    fun restart() {
        slots.fill(-1)
        startedAt = now()
        received = 0
        earlier.clear()
        stretch = Stretch(startedAt)
    }

    /** 从 [restart] 到现在平均多快。 */
    @Synchronized
    fun average(): Long = received * 1000 / (now() - startedAt).coerceAtLeast(SLOT_MS)

    @Synchronized
    fun bytesPerSecond(): Long {
        val time = now()
        val newest = time / SLOT_MS
        val total = slots.indices.sumOf { if (slots[it] > newest - SLOTS) bytes[it] else 0 }
        // 最早的一格还在，最新的一格还没过完
        val span = time - maxOf(startedAt, (newest - SLOTS + 1) * SLOT_MS)
        return if (span < SLOT_MS) 0 else total * 1000 / span
    }

    companion object {
        private const val SLOT_MS = 250L
        private const val SLOTS = 12
        const val WINDOW_MS = SLOT_MS * SLOTS

        /** 更早下载的不能说明现在的网速。 */
        const val RECENT_MS = 30_000L

        /** 一小段不到 1 毫秒也有，留这么多段够凑出 [WINDOW_MS] 里的大部分。 */
        const val MAX_STRETCHES = 40
    }
}
