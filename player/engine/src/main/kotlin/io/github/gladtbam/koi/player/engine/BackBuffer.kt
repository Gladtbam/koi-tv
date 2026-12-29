package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.upstream.Allocator

/**
 * 播过的画面留多久再丢，后退时直接从内存里接着放，不用重新下载。
 *
 * 播过的和还没播的共用 [totalBytes]，播过的多占了，前面就缓冲得少。Media3 自带的做法只能定一个固定的时长：
 * 码率高的片子光是播过的就能占满，前面一点都读不进来，播放停住。所以按每一段实际占多少内存来分，依次满足：
 * 前面 [AHEAD_FIRST_US]、播过的 [KEPT_FIRST_US]、前面 [AHEAD_THEN_US]、播过的 [MAX_KEPT_US]，剩下的都给前面。
 *
 * 都在播放线程上调用。
 */
internal class BackBuffer(private val totalBytes: Int) {
    private val loaded = LoadedBytes()

    /** 内存清空了，从 [positionUs] 重新读。 */
    fun restart(positionUs: Long) = loaded.restart(positionUs)

    /** [bytes] 的内存刚放掉了。 */
    fun onDiscarded(bytes: Int) = loaded.onDiscarded(bytes)

    /** 正在放 [positionUs]、已经读到 [bufferedUs]、一共占着 [allocatedBytes] 时，返回的位置以前的可以丢了。 */
    fun discardBeforeUs(positionUs: Long, bufferedUs: Long, allocatedBytes: Int): Long {
        // 整个片子都读完了，留着的不会挤占别的
        if (bufferedUs == C.TIME_END_OF_SOURCE) return positionUs - MAX_KEPT_US
        loaded.onLoaded(bufferedUs, allocatedBytes)
        // 要从关键帧开始留，实际留着的比算的多。内存占满了、前面又不多了，就全让出来
        if (isFull(allocatedBytes) && bufferedUs - positionUs < ENOUGH_AHEAD_US) return positionUs
        val playedBytes = loaded.until(positionUs)
        fun leftAfter(aheadUs: Long) = totalBytes - (loaded.until(positionUs + aheadUs) - playedBytes)
        fun keptWithin(bytes: Double) = positionUs - loaded.positionAt(playedBytes - bytes.coerceAtLeast(0.0))
        val keptUs = maxOf(
            keptWithin(leftAfter(AHEAD_FIRST_US)).coerceAtMost(KEPT_FIRST_US),
            keptWithin(leftAfter(AHEAD_THEN_US)).coerceAtMost(MAX_KEPT_US),
        )
        return (positionUs - keptUs).also(loaded::forgetBefore)
    }

    /**
     * 占满了，前面却快放完了：关键帧隔得远、码率又高，光是最近一个关键帧到现在这一段就占满了内存。
     * 这时连关键帧也不留，不然一点都丢不掉，前面读不进来，播放就停在这里。
     */
    fun isStarved(positionUs: Long, bufferedUs: Long, allocatedBytes: Int): Boolean =
        bufferedUs != C.TIME_END_OF_SOURCE && isFull(allocatedBytes) && bufferedUs - positionUs < STARVED_AHEAD_US

    private fun isFull(allocatedBytes: Int): Boolean = allocatedBytes >= totalBytes / 100 * FULL_PERCENT

    private companion object {
        const val AHEAD_FIRST_US = 20_000_000L
        const val KEPT_FIRST_US = 15_000_000L
        const val AHEAD_THEN_US = 30_000_000L
        const val MAX_KEPT_US = 30_000_000L
        const val ENOUGH_AHEAD_US = 10_000_000L
        const val STARVED_AHEAD_US = 5_000_000L
        const val FULL_PERCENT = 90
    }
}

/**
 * 从 [restart] 起，读到片子的每个位置时一共读了多少字节。两个点之间按直线算；
 * 记录以外的地方按记录里的平均码率往外推。
 */
private class LoadedBytes {
    private class Point(val positionUs: Long, val bytes: Double)

    private val points = ArrayDeque<Point>()
    private var discarded = 0L

    fun restart(positionUs: Long) {
        points.clear()
        points += Point(positionUs, 0.0)
        discarded = 0
    }

    fun onDiscarded(bytes: Int) {
        discarded += bytes
    }

    fun onLoaded(positionUs: Long, allocatedBytes: Int) {
        val last = points.lastOrNull() ?: return
        // 关掉一条轨道时它占的内存直接放掉了，没有经过 onDiscarded
        val bytes = maxOf(last.bytes, (allocatedBytes + discarded).toDouble())
        if (positionUs - last.positionUs >= STEP_US) points += Point(positionUs, bytes)
    }

    fun forgetBefore(positionUs: Long) {
        while (points.size > 2 && points[1].positionUs <= positionUs) points.removeFirst()
    }

    fun until(positionUs: Long): Double {
        val (from, to) = around { it.positionUs >= positionUs } ?: return 0.0
        return from.bytes + (positionUs - from.positionUs) * (to.bytes - from.bytes) / (to.positionUs - from.positionUs)
    }

    /** 读到哪里时一共读了 [bytes]。算不出来时当作很早，也就是都留着。 */
    fun positionAt(bytes: Double): Long {
        val (from, to) = around { it.bytes >= bytes } ?: return Long.MIN_VALUE / 2
        if (to.bytes <= from.bytes) return Long.MIN_VALUE / 2
        return from.positionUs +
            ((bytes - from.bytes) * (to.positionUs - from.positionUs) / (to.bytes - from.bytes)).toLong()
    }

    /** 要找的位置两边的点；不在记录里时是头尾两个点。 */
    private inline fun around(reached: (Point) -> Boolean): Pair<Point, Point>? {
        if (points.size < 2) return null
        val next = points.indexOfFirst(reached)
        return if (next > 0) points[next - 1] to points[next] else points.first() to points.last()
    }

    private companion object {
        const val STEP_US = 500_000L
    }
}

/** 留着播过的画面的媒体源，缓冲一共占 [totalBytes]，见 [BackBuffer]。 */
internal class BackBufferSource(source: MediaSource, private val totalBytes: Int) : WrappingMediaSource(source) {

    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod =
        BackBufferPeriod(super.createPeriod(id, allocator, startPositionUs), allocator, BackBuffer(totalBytes))

    override fun releasePeriod(mediaPeriod: MediaPeriod) = super.releasePeriod((mediaPeriod as BackBufferPeriod).period)
}

internal class BackBufferPeriod(
    period: MediaPeriod,
    private val allocator: Allocator,
    private val backBuffer: BackBuffer,
) : ForwardingPeriod(period) {

    override fun prepare(callback: MediaPeriod.Callback, positionUs: Long) {
        backBuffer.restart(positionUs)
        super.prepare(callback, positionUs)
    }

    override fun seekToUs(positionUs: Long): Long = period.seekToUs(positionUs).also { actualUs ->
        // 内存里没有要去的位置时，前面读到的都清掉了
        if (period.bufferedPositionUs == actualUs) backBuffer.restart(actualUs)
    }

    /** 从关键帧开始留，不然退回去的第一段解不出来；[BackBuffer.isStarved] 时除外。 */
    override fun discardBuffer(positionUs: Long, toKeyframe: Boolean) {
        val before = allocator.totalBytesAllocated
        val bufferedUs = period.bufferedPositionUs
        period.discardBuffer(
            backBuffer.discardBeforeUs(positionUs, bufferedUs, before),
            !backBuffer.isStarved(positionUs, bufferedUs, before),
        )
        backBuffer.onDiscarded((before - allocator.totalBytesAllocated).coerceAtLeast(0))
    }
}
