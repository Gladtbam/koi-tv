package io.github.gladtbam.koi.player.engine

import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicInteger

/**
 * 字幕层每帧的耗时统计。调试版定期写进日志，用来检查同步效果，也给之后的分级降级定阈值。
 *
 * 除 [countStale] 外都只在渲染线程上调用。
 */
internal class OverlayFrameStats {

    private val libassNs = LongArray(WINDOW)
    private var libassCount = 0
    private val presentNs = LongArray(WINDOW)
    private var presentCount = 0
    private val slackNs = LongArray(WINDOW)
    private var slackCount = 0
    private var presented = 0
    private var late = 0
    private var unchanged = 0
    private val stale = AtomicInteger()
    private var lastLogMs = SystemClock.elapsedRealtime()

    /** libass 排版一帧花的时间，每帧都记。 */
    fun recordLibass(ns: Long) {
        libassNs[libassCount % WINDOW] = ns
        libassCount++
    }

    /**
     * 画好并提交了一帧。[slackNs] 是提交时离视频帧上屏还剩的时间，负数表示晚了；
     * 暂停时的重画没有对应的视频帧，传 null。
     */
    fun recordPresented(ns: Long, slackNs: Long?) {
        presentNs[presentCount % WINDOW] = ns
        presentCount++
        presented++
        if (slackNs != null) {
            this.slackNs[slackCount % WINDOW] = slackNs
            slackCount++
            if (slackNs < 0) late++
        }
    }

    /** 内容和屏幕上的一样，没有提交。 */
    fun recordUnchanged() {
        unchanged++
    }

    /** 上一帧还没开始画，新一帧就来了，上一帧被跳过。在播放线程上调用。 */
    fun countStale() {
        stale.incrementAndGet()
    }

    fun logIfDue(tag: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastLogMs < LOG_INTERVAL_MS) return
        lastLogMs = now
        log(tag)
    }

    fun log(tag: String) {
        Log.d(
            tag,
            "frames: presented=$presented unchanged=$unchanged late=$late stale=${stale.get()}; " +
                "libass ms ${summary(libassNs, libassCount)}; present ms ${summary(presentNs, presentCount)}; " +
                "slack ms ${summary(slackNs, slackCount)}",
        )
    }

    private fun summary(samples: LongArray, count: Int): String {
        val n = minOf(count, WINDOW)
        if (n == 0) return "-"
        val sorted = samples.copyOf(n).apply { sort() }
        fun ms(ns: Long) = "%.1f".format(ns / 1_000_000.0)
        return "min=${ms(sorted[0])} p50=${ms(sorted[n / 2])} p95=${ms(sorted[(n * 95 / 100).coerceAtMost(n - 1)])} max=${ms(sorted[n - 1])}"
    }

    private companion object {
        /** 只看最近这么多帧，24fps 下约 10 秒。 */
        const val WINDOW = 256
        const val LOG_INTERVAL_MS = 10_000L
    }
}
