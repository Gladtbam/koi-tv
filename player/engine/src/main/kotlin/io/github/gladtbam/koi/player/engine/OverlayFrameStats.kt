package io.github.gladtbam.koi.player.engine

import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicInteger

/** 字幕层从开始播放起提交的帧数、其中晚于视频的、没能赶上视频的。 */
internal class FrameTotals(val presented: Int, val late: Int, val missed: Int)

/**
 * 字幕层的统计。调试版定期写进日志，用来检查同步效果、调降级阈值；播放信息里显示总数和降级档位。
 * 一次播放一份，字幕层重建（比如窗口重建）时接着累计。
 *
 * 显示线程、预渲染线程和播放线程都会写，方法都加锁；调用频率是每帧几次，锁的开销可以忽略。
 */
internal class OverlayFrameStats {

    private class Samples {
        private val values = LongArray(WINDOW)
        private var count = 0

        fun add(value: Long) {
            values[count % WINDOW] = value
            count++
        }

        fun summary(): String {
            val n = minOf(count, WINDOW)
            if (n == 0) return "-"
            val sorted = values.copyOf(n).apply { sort() }
            fun ms(ns: Long) = "%.1f".format(ns / 1_000_000.0)
            return "min=${ms(sorted[0])} p50=${ms(sorted[n / 2])} " +
                "p95=${ms(sorted[(n * 95 / 100).coerceAtMost(n - 1)])} max=${ms(sorted[n - 1])}"
        }
    }

    private val libassNs = Samples()
    private val presentNs = Samples()
    private val slackNs = Samples()
    private var prerendered = 0
    private var urgent = 0
    private var presented = 0
    private var late = 0
    private var unchanged = 0
    private var missed = 0
    private var mispredicted = 0
    private val stale = AtomicInteger()
    private var lastLogMs = SystemClock.elapsedRealtime()

    /** 现在的降级档位，见 [SubtitleLevelController]。预渲染线程写，主线程读。 */
    @Volatile
    var level: Int = 0

    /** libass 现在按多大的画布排版，降级后比缓冲区小；还没画过时为 null。 */
    @Volatile
    var renderSize: SubtitleSize? = null
        private set

    /** 每帧都调用，没变时不新建对象。 */
    fun setRenderSize(width: Int, height: Int) {
        val last = renderSize
        if (last?.width != width || last.height != height) renderSize = SubtitleSize(width, height)
    }

    @Synchronized
    fun totals() = FrameTotals(presented = presented, late = late, missed = missed)

    /** libass 画一帧（连同上传纹理）花的时间。[isUrgent] 表示是显示线程等着要的，不是提前画的。 */
    @Synchronized
    fun recordLibass(ns: Long, isUrgent: Boolean) {
        libassNs.add(ns)
        if (isUrgent) urgent++ else prerendered++
    }

    /**
     * 画好并提交了一帧。[slackNs] 是提交时离视频帧上屏还剩的时间，负数表示晚了；
     * 暂停时的重画没有对应的视频帧，传 null。
     */
    @Synchronized
    fun recordPresented(ns: Long, slackNs: Long?) {
        presentNs.add(ns)
        presented++
        if (slackNs != null) {
            this.slackNs.add(slackNs)
            if (slackNs < 0) late++
        }
    }

    /** 内容和屏幕上的一样，没有提交。 */
    @Synchronized
    fun recordUnchanged() {
        unchanged++
    }

    /** 等的那一帧还没画好，下一帧就来了，这帧的字幕没能上屏。 */
    @Synchronized
    fun countMissed() {
        missed++
    }

    /** 预测的帧时间和实际的对不上，提前画好的作废。 */
    @Synchronized
    fun countMispredicted() {
        mispredicted++
    }

    /** 上一帧的请求还没处理，新一帧就来了。在播放线程上调用。 */
    fun countStale() {
        stale.incrementAndGet()
    }

    @Synchronized
    fun isLogDue(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastLogMs < LOG_INTERVAL_MS) return false
        lastLogMs = now
        return true
    }

    @Synchronized
    fun log(tag: String, state: String?) {
        Log.d(
            tag,
            "frames: presented=$presented unchanged=$unchanged late=$late missed=$missed stale=${stale.get()}; " +
                "libass: prerendered=$prerendered urgent=$urgent mispredicted=$mispredicted ms " +
                "${libassNs.summary()}; " +
                "present ms ${presentNs.summary()}; slack ms ${slackNs.summary()}" +
                (state?.let { "; $it" } ?: ""),
        )
    }

    private companion object {
        /** 只看最近这么多帧，24fps 下约 10 秒。 */
        const val WINDOW = 256
        const val LOG_INTERVAL_MS = 10_000L
    }
}
