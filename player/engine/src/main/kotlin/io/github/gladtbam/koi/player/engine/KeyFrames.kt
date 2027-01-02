package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.SeekMap
import kotlin.math.abs

/**
 * 视频里的关键帧在哪，来自文件的索引。跳到关键帧上马上就有画面；跳到两个关键帧中间时，要从前一个开始读、一路解码过去，
 * 关键帧相隔十秒很常见，弱设备要等上几秒。在加载线程上记，在主线程上读。
 */
@OptIn(UnstableApi::class)
internal class KeyFrames {
    @Volatile
    private var index: SeekMap? = null

    fun onSeekMap(seekMap: SeekMap) {
        index = seekMap
    }

    /**
     * 从 [fromMillis] 跳到 [targetMillis] 时，改去附近的哪个关键帧。最多差跳的距离的一半，所以总是朝着要去的方向，
     * 连按几下也一直往前走；跳得再远，也不超过 [MAX_OFF_MS]。附近没有，或者文件没有索引时就是 [targetMillis]。
     */
    fun near(targetMillis: Long, fromMillis: Long): Long {
        val seekMap = index?.takeIf { it.isSeekable } ?: return targetMillis
        val points = seekMap.getSeekPoints(targetMillis * 1_000)
        // 太靠近结尾的不要，一跳过去就播完了
        val duration = seekMap.durationUs
        val last = if (duration == C.TIME_UNSET) Long.MAX_VALUE else duration / 1_000 - END_MARGIN_MS
        val furthest = minOf(abs(targetMillis - fromMillis) / 2, MAX_OFF_MS)
        return sequenceOf(points.first, points.second)
            // 播放器的位置只到毫秒，要取整到关键帧之后：差一点没到的话，又要从前一个关键帧开始解码
            .map { (it.timeUs + 999) / 1_000 }
            .filter { abs(it - targetMillis) <= furthest && it <= maxOf(last, targetMillis) }
            .minByOrNull { abs(it - targetMillis) } ?: targetMillis
    }

    private companion object {
        const val MAX_OFF_MS = 10_000L
        const val END_MARGIN_MS = 1_000L
    }
}

/** 把读到的索引也告诉 [keyFrames]。 */
@OptIn(UnstableApi::class)
internal fun ExtractorsFactory.recordingKeyFrames(keyFrames: KeyFrames): ExtractorsFactory = wrappingOutput { output ->
    object : ExtractorOutput by output {
        override fun seekMap(seekMap: SeekMap) {
            keyFrames.onSeekMap(seekMap)
            output.seekMap(seekMap)
        }
    }
}
