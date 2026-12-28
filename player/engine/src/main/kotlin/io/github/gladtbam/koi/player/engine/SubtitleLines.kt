package io.github.gladtbam.koi.player.engine

import android.util.Log
import io.github.peerless2012.ass.AssTrack
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentSkipListSet
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** 一条字幕里每句开始的时间（毫秒，从小到大），用来跳到上一句、下一句。 */
internal class SubtitleLines private constructor(val starts: LongArray) {

    /**
     * 重听时跳到哪：[positionMillis] 正在说的这句刚开始时是前一句，已经说了一会儿时是这句。
     * 最近的一句也在 [MAX_BACK_MS] 之前时返回 null：中间可能有没读到的，不能一下跳那么远。
     */
    fun previous(positionMillis: Long): Long? =
        starts.lastOrNull { it <= positionMillis - REPLAY_AFTER_MS }?.takeIf { positionMillis - it <= MAX_BACK_MS }

    /** 下一句；后面的还没读到，或者已经是最后一句时返回 null。 */
    fun next(positionMillis: Long): Long? =
        starts.firstOrNull { it > positionMillis + MIN_FORWARD_MS }?.takeIf { it - positionMillis <= MAX_FORWARD_MS }

    companion object {
        /** 这句说了这么久以后，重听的就是这句，不是前一句。 */
        private const val REPLAY_AFTER_MS = 1_500L
        private const val MAX_BACK_MS = 60_000L

        /** 马上就要开始的那句不算下一句，跳过去等于没跳。 */
        private const val MIN_FORWARD_MS = 300L
        private const val MAX_FORWARD_MS = 180_000L

        /** 两句开始得比这还近就当作一句：双语字幕的两行、两个人同时说话。 */
        private const val SAME_TIME_MS = 200L

        /** 同样的文字接着上一段出现时是同一句：渐变之类的效果会把一句拆成好多段。 */
        private const val CONTINUES_MS = 50L

        /** [starts] 是每句开始的时间，顺序不限。 */
        fun ofStarts(starts: Collection<Long>): SubtitleLines {
            val sorted = starts.sorted()
            val kept = mutableListOf<Long>()
            sorted.forEach { if (kept.isEmpty() || it - kept.last() > SAME_TIME_MS) kept += it }
            return SubtitleLines(kept.toLongArray())
        }

        /** [values] 每三个数是一段：开始、结束和文字的哈希，见 koi_ass_events.c。 */
        fun ofDialogue(values: LongArray): SubtitleLines {
            val pieces = (0 until values.size / 3).sortedBy { values[it * 3] }
            // 每种文字最近一段的结束时间
            val ends = HashMap<Long, Long>()
            val starts = mutableListOf<Long>()
            for (piece in pieces) {
                val start = values[piece * 3]
                val end = values[piece * 3 + 1]
                val text = values[piece * 3 + 2]
                val previousEnd = ends[text]
                if (previousEnd == null || start > previousEnd + CONTINUES_MS) starts += start
                ends[text] = maxOf(end, previousEnd ?: end)
            }
            return ofStarts(starts)
        }
    }
}

/** 从 libass 的字幕轨里取对白的时间。片子里的 ASS 边读边交给 libass，只取得到读过的部分；外挂的是整个文件。 */
internal object AssDialogue {
    fun lines(track: AssTrack): SubtitleLines? = track.withNative(::nativeLines)?.let(SubtitleLines::ofDialogue)

    @JvmStatic
    private external fun nativeLines(track: Long): LongArray?
}

private val trackLock = try {
    AssTrack::class.java.getDeclaredField("lock").apply { isAccessible = true }
} catch (e: ReflectiveOperationException) {
    Log.w("AssTrack", "拿不到 libass 字幕轨的锁，不能按 ASS 字幕跳转，也认不出坏字幕", e)
    null
}

/** 拿着锁把字幕轨的指针交给 libkoiass.so 里的函数。已经释放，或者那个库没有加载时不执行，返回 null。 */
internal fun <T> AssTrack.withNative(block: (Long) -> T): T? {
    if (!KoiAssLibrary.loaded || trackLock == null) return null
    return (trackLock.get(this) as ReentrantLock).withLock { if (released) null else block(nativeAssTrack) }
}

/**
 * SRT、PGS 等不归 libass 管的字幕，解析时记下每句开始的时间，按播放器里的格式 ID 分开。
 * 在读文件的线程上记，在别的线程上取。
 */
internal class CueTimeline {
    private val starts = ConcurrentHashMap<String, ConcurrentSkipListSet<Long>>()

    fun add(formatId: String?, startUs: Long) {
        starts.getOrPut(key(formatId) ?: return) { ConcurrentSkipListSet() } += startUs / 1000
    }

    /** 没有记到时返回 null。 */
    fun lines(formatId: String?): SubtitleLines? =
        starts[key(formatId) ?: return null]?.takeIf { it.isNotEmpty() }?.let(SubtitleLines::ofStarts)

    /** 播放器合并多个来源时会在 ID 前加上来源序号（`1:3`），取冒号后面的部分来比。 */
    private fun key(formatId: String?): String? = formatId?.substringAfter(':')
}
