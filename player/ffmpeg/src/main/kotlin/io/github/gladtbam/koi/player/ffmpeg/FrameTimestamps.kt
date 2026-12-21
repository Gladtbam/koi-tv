package io.github.gladtbam.koi.player.ffmpeg

import androidx.media3.common.C
import androidx.media3.common.MimeTypes

/**
 * 给软解出来的帧定显示时间。
 *
 * 多数容器给每一包的是显示时间（PTS），FFmpeg 重排帧时把它跟着帧走，直接用就行。
 * 但 Matroska 的 VfW 兼容模式（VC-1 在 MKV 里只能这样存）和 AVI 给的是解码顺序的时间：
 * 有 B 帧时，FFmpeg 按显示顺序出帧，帧上带的却是解码顺序的时间，有的帧比前一帧还早，
 * 播放器会当成迟到的帧丢掉。
 *
 * 这种流按 FFmpeg 自己读 MKV 的做法，把时间当成解码时间（DTS）送进去。解码器每出一帧，
 * 带的是“送进去后让它出帧的那一包”的时间；解码器压着 [reorderDelay] 帧，所以这个时间
 * 比该帧的显示时间晚正好这么多帧，减掉就是显示时间。这样不用记录送进去的每一包，
 * 解码器丢帧（比如跳转后开放 GOP 开头的 B 帧）也不会让后面的帧错位。
 *
 * 事先知道是解码顺序的（[decodeOrder] 为 true）一开始就这样处理；其他的如果出帧的时间往回走了两次，
 * 也改成这样处理，之后一直如此。
 *
 * 只在解码线程上用。
 */
internal class FrameTimestamps(decodeOrder: Boolean) {

    /** 送进 FFmpeg 的时间是不是当成解码时间。 */
    var decodeOrder = decodeOrder
        private set

    /** 一帧的时长，按相邻两包时间差的最小值估计；还不知道时是 [C.TIME_UNSET]。 */
    var frameDurationUs = C.TIME_UNSET
        private set

    private var lastInputUs = C.TIME_UNSET
    private var lastOutputUs = C.TIME_UNSET
    private var backwardOutputs = 0

    /** 上一次回走以来往前走的帧数，够多了就忘掉之前的回走。 */
    private var forwardOutputs = 0

    /** 送一包前调用。 */
    fun onInput(timeUs: Long) {
        if (lastInputUs != C.TIME_UNSET) {
            val delta = timeUs - lastInputUs
            if (delta > 0 && (frameDurationUs == C.TIME_UNSET || delta < frameDurationUs)) frameDurationUs = delta
        }
        lastInputUs = timeUs
    }

    /**
     * 取出一帧后调用，返回它的显示时间。
     *
     * @param frameTimeUs FFmpeg 给的时间：按显示时间送进去时是这一帧自己那一包的时间，
     *   按解码时间送进去时是让它出帧的那一包的时间；没有时是 [NO_TIME]。
     * @param reorderDelay 解码器压着几帧（FFmpeg 的 `has_b_frames`）。
     */
    fun onOutput(frameTimeUs: Long, reorderDelay: Int): Long {
        val timeUs = if (decodeOrder) {
            displayTime(frameTimeUs, reorderDelay)
        } else {
            if (lastOutputUs != C.TIME_UNSET && frameTimeUs != NO_TIME && frameTimeUs < lastOutputUs) {
                backwardOutputs++
                forwardOutputs = 0
                if (backwardOutputs >= BACKWARD_OUTPUTS_TO_SWITCH) decodeOrder = true
            } else if (++forwardOutputs >= FORWARD_OUTPUTS_TO_FORGET) {
                // 隔了很久的两处坏数据不算：真按解码顺序送的流每组 B 帧都会回走
                backwardOutputs = 0
            }
            if (frameTimeUs == NO_TIME) nextAfterLast() else frameTimeUs
        }
        lastOutputUs = timeUs
        return timeUs
    }

    /** 跳转后解码器清空了，下一帧不和之前的比。 */
    fun reset() {
        lastInputUs = C.TIME_UNSET
        lastOutputUs = C.TIME_UNSET
    }

    private fun displayTime(frameTimeUs: Long, reorderDelay: Int): Long {
        // 流结束后取剩下的帧时没有包了，接着上一帧排
        if (frameTimeUs == NO_TIME) return nextAfterLast()
        val duration = frameDurationUs.takeIf { it != C.TIME_UNSET } ?: return frameTimeUs
        return frameTimeUs - reorderDelay * duration
    }

    private fun nextAfterLast(): Long = when {
        lastOutputUs == C.TIME_UNSET -> NO_TIME
        frameDurationUs == C.TIME_UNSET -> lastOutputUs
        else -> lastOutputUs + frameDurationUs
    }

    companion object {
        /** FFmpeg 的 AV_NOPTS_VALUE。 */
        const val NO_TIME = Long.MIN_VALUE

        /** 正常的流出帧时间不会往回走；回走两次才改，免得一次坏数据就切换。 */
        private const val BACKWARD_OUTPUTS_TO_SWITCH = 2

        /** 连着这么多帧往前走，就忘掉之前的回走（约两秒）。 */
        private const val FORWARD_OUTPUTS_TO_FORGET = 60

        /**
         * 事先就知道时间是解码顺序的：MKV 里的 VC-1（只能用 VfW 兼容模式存）和 AVI 里的视频。
         * MKV 里用 VfW 模式存的其他编码 Media3 看不出来，靠出帧时检测。
         */
        fun isDecodeOrder(sampleMimeType: String?, containerMimeType: String?): Boolean =
            containerMimeType == MimeTypes.VIDEO_AVI ||
                (sampleMimeType == MimeTypes.VIDEO_VC1 && containerMimeType == MimeTypes.VIDEO_MATROSKA)
    }
}
