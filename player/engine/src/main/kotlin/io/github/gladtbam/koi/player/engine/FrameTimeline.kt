package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C

/**
 * 正在看的这一段里每一帧视频的时间，逐帧后退时据此知道上一帧在哪。帧率会变的片子也准，不用按帧率推算。
 *
 * 时间从送进解码器的数据里记（见 [FrameAdvancingRenderer]），文件和服务器转出来的流都一样。只留最近的 [capacity] 帧，
 * 够一整个 GOP。播放线程写，主线程读。
 */
internal class FrameTimeline(private val capacity: Int = DEFAULT_CAPACITY) {

    /** 从小到大排好的前 [count] 个，中间没有漏掉的帧；最后几个可能还缺：解码顺序和显示顺序不同，前面的帧可能还没读到。 */
    private val times = LongArray(capacity)
    private var count = 0

    /** 显示过的最后一帧。解码器按显示顺序出帧，它之前的帧一定都读到了。 */
    private var shownUs = C.TIME_UNSET

    /** 跳转过，接下来从另一个关键帧开始读。 */
    private var restarted = false

    /** 跳转了：之后读到的要是接不上已经记下的，就重新记。 */
    @Synchronized
    fun restart() {
        restarted = true
    }

    /** 读到了 [timeUs] 这一帧，按解码顺序调用。 */
    @Synchronized
    fun add(timeUs: Long) {
        if (restarted) {
            restarted = false
            // 从记下的这一段中间重新读起，后面的接得上；从别处读起，中间就有不知道的帧了
            if (count == 0 || timeUs < times[0] || shownUs == C.TIME_UNSET || timeUs > shownUs) clear()
        }
        val found = times.binarySearch(timeUs, 0, count)
        if (found >= 0) return
        var index = -found - 1
        if (count == capacity) {
            if (index == 0) return
            times.copyInto(times, destinationOffset = 0, startIndex = 1, endIndex = count)
            count--
            index--
        }
        times.copyInto(times, destinationOffset = index + 1, startIndex = index, endIndex = count)
        times[index] = timeUs
        count++
    }

    /** 显示了 [timeUs] 这一帧。 */
    @Synchronized
    fun onShown(timeUs: Long) {
        if (shownUs == C.TIME_UNSET || timeUs > shownUs) shownUs = timeUs
    }

    /** 显示过的 [timeUs] 这一帧的上一帧；不知道时为 null，比如它是这一段的第一帧。 */
    @Synchronized
    fun previous(timeUs: Long): Long? {
        if (shownUs == C.TIME_UNSET || timeUs > shownUs) return null
        // 有的格式解码后时间会重新算，和读到的差一点点
        val index = times.binarySearch(timeUs - TOLERANCE_US, 0, count).let { if (it >= 0) it else -it - 2 }
        return if (index >= 0) times[index] else null
    }

    /** 最近这些帧平均隔多久；帧太少时为 null。 */
    @Synchronized
    fun intervalUs(): Long? {
        val frames = minOf(count - 1, INTERVAL_FRAMES)
        return if (frames < MIN_INTERVAL_FRAMES) null else (times[count - 1] - times[count - 1 - frames]) / frames
    }

    private fun clear() {
        count = 0
        shownUs = C.TIME_UNSET
    }

    private companion object {
        /** 60 帧的片子 17 秒，一般的 GOP 不超过 10 秒。 */
        const val DEFAULT_CAPACITY = 1024
        const val TOLERANCE_US = 500L
        const val INTERVAL_FRAMES = 32
        const val MIN_INTERVAL_FRAMES = 4
    }
}
