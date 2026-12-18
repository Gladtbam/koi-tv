package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C

/** 预渲染好的一帧字幕。内容不变的几帧共用同一个对象，按引用计数释放。 */
internal interface SharedFrame {
    /** 图片占用的字节数，用来限制预渲染的总量。 */
    val bytes: Long

    fun retain()

    fun release()
}

/**
 * 按视频帧时间排好的预渲染字幕。队列里每一项持有帧的一个引用，取出时把引用交给调用方，丢掉时释放。
 *
 * 相邻几项可以是同一个帧对象（内容没变），占用的字节只算一次。不是线程安全的。
 */
internal class SubtitleFrameQueue<T : SharedFrame> {

    private class Entry<T>(val ptsUs: Long, val frame: T)

    private val entries = ArrayDeque<Entry<T>>()

    /** 队列里不同的帧一共占用的字节数。 */
    var bytes = 0L
        private set

    val size: Int
        get() = entries.size

    /** 队尾那一帧的时间，空的时候为 [C.TIME_UNSET]。 */
    val lastPtsUs: Long
        get() = entries.lastOrNull()?.ptsUs ?: C.TIME_UNSET

    /** 加到队尾，接管 [frame] 的一个引用。时间必须晚于队尾。 */
    fun add(ptsUs: Long, frame: T) {
        val last = entries.lastOrNull()
        require(last == null || ptsUs > last.ptsUs) { "Frames must be added in presentation order" }
        if (last == null || last.frame !== frame) bytes += frame.bytes
        entries.addLast(Entry(ptsUs, frame))
    }

    /** 丢掉早于 [ptsUs] 的帧。 */
    fun dropBefore(ptsUs: Long) {
        while (entries.isNotEmpty() && entries.first().ptsUs < ptsUs) removeFirst()?.release()
    }

    /** 队首是不是 [ptsUs] 这一帧，误差在 [toleranceUs] 以内。 */
    fun headMatches(ptsUs: Long, toleranceUs: Long): Boolean {
        val head = entries.firstOrNull() ?: return false
        return head.ptsUs in (ptsUs - toleranceUs)..(ptsUs + toleranceUs)
    }

    /** 取出 [ptsUs] 这一帧，引用交给调用方；更早的帧丢掉。没有这一帧时返回 null。 */
    fun take(ptsUs: Long, toleranceUs: Long): T? {
        dropBefore(ptsUs - toleranceUs)
        if (!headMatches(ptsUs, toleranceUs)) return null
        return removeFirst()
    }

    fun clear() {
        while (entries.isNotEmpty()) removeFirst()?.release()
    }

    private fun removeFirst(): T? {
        val entry = entries.removeFirstOrNull() ?: return null
        val newHead = entries.firstOrNull()
        if (newHead == null || newHead.frame !== entry.frame) bytes -= entry.frame.bytes
        return entry.frame
    }
}
