package io.github.gladtbam.koi.player.engine

import android.os.SystemClock

/**
 * 从网络下载的速度：[bytesPerSecond] 是最近 [WINDOW_MS] 里的，缓冲时用；[whileDownloading] 不算停着不下载的时候，平时用。
 * [add] 在读取线程上调用，[onWanted] 在播放线程上，其余在主线程上。
 */
internal class DownloadSpeed(
    /** 还在往存储空间里下载：播放器不要数据的时候也没有停。 */
    private val isFilling: () -> Boolean = { false },
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    /** 每格 [SLOT_MS] 收到的字节，按时间轮着用。 */
    private val bytes = LongArray(SLOTS)
    private val slots = LongArray(SLOTS) { -1 }
    private var startedAt = now()

    /** [startedAt] 以来收到的字节。 */
    private var received = 0L

    /** 播放器现在要不要数据：缓冲满了就不要，放掉一些再要。 */
    @Volatile
    private var wanted = true

    /** 正在下载的这一段和以前量到过的几段，新的在后面。 */
    private var stretch = Stretch(startedAt)
    private val earlier = ArrayDeque<Stretch>()

    /** 最近一次收到数据，或者停过以后又开始要是什么时候。 */
    private var lastAt = startedAt

    /** 要数据却断了一会儿以后，又收到是什么时候。 */
    private var resumedAt = startedAt

    /** 连着下载的一段时间，从 [from] 开始量。 */
    private class Stretch(val from: Long) {
        var to = from
        var bytes = 0L
        val millis get() = to - from

        /** 这一段很长时，最后 [WINDOW_MS] 里有多快；没那么长时为 null。网速中间变过，不能按整段平均。 */
        var latest: Long? = null
        val recentMillis get() = if (latest == null) millis else WINDOW_MS
        val recentBytes get() = latest?.let { it * WINDOW_MS / 1000 } ?: bytes
    }

    fun onWanted(wanted: Boolean) {
        if (wanted == this.wanted) return
        // 先问再拿锁：那边也有自己的锁
        val paused = wanted && !isFilling()
        synchronized(this) {
            if (paused) begin(now())
            this.wanted = wanted
        }
    }

    /** 停过以后接着下载：停着的时候系统还在收，攒下的一读就有，比网速快得多，所以过 [SETTLE_MS] 才开始量。 */
    private fun begin(time: Long) {
        if (stretch.bytes > 0) earlier += stretch
        stretch = Stretch(time + SETTLE_MS)
        // 停着的时候不是断了
        lastAt = time
        while (earlier.size > MAX_STRETCHES) earlier.removeFirst()
    }

    /**
     * 下载时有多快。缓冲满了以后每隔一会儿才下载一小段，按整段时间平均只会得到影片的码率，看起来像是网速很慢；
     * 那一小段又多半是停着时攒下的，量不出来，这时是最近一次量到的：网速慢到填不满缓冲时，就又量得到了。还没量到过时为 null。
     */
    fun whileDownloading(): Long? {
        // 要数据却没有收到，也是慢
        val expects = wanted || isFilling()
        return synchronized(this) { measured(expects) }
    }

    private fun measured(expects: Boolean): Long? {
        val time = now()
        if (expects) stretch.to = maxOf(time, stretch.from)
        if (isLong(time) && time - stretch.to < SLOT_MS) return bytesPerSecond()
        var bytes = 0L
        var millis = 0L
        for (one in listOf(stretch) + earlier.reversed()) {
            if (millis >= WINDOW_MS) break
            bytes += one.recentBytes
            millis += one.recentMillis
        }
        return if (millis < SLOT_MS) null else bytes * 1000 / millis
    }

    /** 这一段够长，[bytesPerSecond] 算的都是它里面的。 */
    private fun isLong(time: Long) = minOf(stretch.millis, time - startedAt) >= WINDOW_MS

    @Synchronized
    fun add(count: Int) {
        val time = now()
        // 播放器不要了还在下载的，是往存储空间里攒
        if (!wanted && time - lastAt > SLOT_MS) begin(time)
        if (time - lastAt >= GAP_MS) onResumed(time)
        lastAt = time
        if (time >= stretch.from) {
            stretch.bytes += count
            stretch.to = time
        }
        val slot = time / SLOT_MS
        val index = (slot % SLOTS).toInt()
        if (slots[index] != slot) {
            // 刚断过的不算：接着很快填满的话，就一直是它了
            if (isLong(time) && time - resumedAt >= WINDOW_MS) stretch.latest = bytesPerSecond()
            slots[index] = slot
            bytes[index] = 0
        }
        bytes[index] += count.toLong()
        received += count
    }

    /** 断了一会儿又收到了：以后填满了，写的应该是断开之前量到的。断开时写的就是现在有多慢，见 [measured]。 */
    private fun onResumed(time: Long) {
        resumedAt = time
        if (stretch.latest != null) return
        val millis = lastAt - stretch.from
        if (millis >= SLOT_MS) stretch.latest = stretch.bytes * 1000 / millis else stretch = Stretch(time)
    }

    /** [bytesPerSecond] 和 [average] 从现在开始量，之前的不算。[whileDownloading] 照旧：跳转以后网速还是那样。 */
    @Synchronized
    fun restart() {
        slots.fill(-1)
        startedAt = now()
        received = 0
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

        /** 系统攒着的最多几 MB，弱一些的盒子也来得及读完。 */
        private const val SETTLE_MS = 500L
        private const val MAX_STRETCHES = 40

        /** 要数据却这么久没有收到，是断了一会儿。 */
        private const val GAP_MS = 1_000L
    }
}
