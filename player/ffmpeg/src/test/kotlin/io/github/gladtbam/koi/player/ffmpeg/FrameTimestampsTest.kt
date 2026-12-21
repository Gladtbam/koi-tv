package io.github.gladtbam.koi.player.ffmpeg

import androidx.media3.common.MimeTypes
import io.github.gladtbam.koi.player.ffmpeg.FrameTimestamps.Companion.NO_TIME
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameTimestampsTest {

    private val frame = 41_708L // 23.976 fps

    private fun slot(n: Int) = 1_000_000L + n * frame

    @Test
    fun `显示时间直接用`() {
        val timestamps = FrameTimestamps(decodeOrder = false)
        // 解码顺序 I0 P3 B1 B2，带的是显示时间，FFmpeg 按显示顺序出帧
        listOf(0, 3, 1, 2).forEach { timestamps.onInput(slot(it)) }
        val out = listOf(0, 1, 2, 3).map { timestamps.onOutput(slot(it), reorderDelay = 1) }
        assertEquals(listOf(slot(0), slot(1), slot(2), slot(3)), out)
        assertFalse(timestamps.decodeOrder)
    }

    @Test
    fun `解码顺序的时间：出帧时间减掉解码器压着的帧数`() {
        val timestamps = FrameTimestamps(decodeOrder = true)
        // 解码顺序 I0 P3 B1 B2 P6 B4 B5，时间按解码顺序是 0、1、2……
        // 压着一帧：送进第 1 包时出 I0，送 B1、B2 时立刻出它们，送第 4 包（P6）时出 P3……
        val triggering = mutableListOf<Long>()
        repeat(7) { timestamps.onInput(slot(it)) }
        for (packet in 1..6) triggering += slot(packet)
        val out = triggering.map { timestamps.onOutput(it, reorderDelay = 1) }
        assertEquals((0..5).map { slot(it) }, out)
    }

    @Test
    fun `跳转后开头的 B 帧被丢掉，后面的帧也不错位`() {
        val timestamps = FrameTimestamps(decodeOrder = true)
        repeat(3) { timestamps.onInput(slot(it)) }
        timestamps.reset()
        // 从关键帧 I(10) 开始，紧跟的两个 B 帧引用上一组画面，解码器丢掉；送 P(13) 时出 I，它排在第 12 格
        (10..13).forEach { timestamps.onInput(slot(it)) }
        assertEquals(slot(12), timestamps.onOutput(slot(13), reorderDelay = 1))
        timestamps.onInput(slot(14))
        assertEquals(slot(13), timestamps.onOutput(slot(14), reorderDelay = 1))
    }

    @Test
    fun `出帧时间往回走两次就改成按解码顺序处理`() {
        val timestamps = FrameTimestamps(decodeOrder = false)
        (0..5).forEach { timestamps.onInput(slot(it)) }
        timestamps.onOutput(slot(1), reorderDelay = 1)
        timestamps.onOutput(slot(2), reorderDelay = 1)
        timestamps.onOutput(slot(0), reorderDelay = 1)
        assertFalse(timestamps.decodeOrder)
        timestamps.onOutput(slot(4), reorderDelay = 1)
        timestamps.onOutput(slot(3), reorderDelay = 1)
        assertTrue(timestamps.decodeOrder)
    }

    @Test
    fun `隔了很久的两次回走不算`() {
        val timestamps = FrameTimestamps(decodeOrder = false)
        timestamps.onOutput(slot(10), reorderDelay = 0)
        timestamps.onOutput(slot(9), reorderDelay = 0)
        (11..80).forEach { timestamps.onOutput(slot(it), reorderDelay = 0) }
        timestamps.onOutput(slot(79), reorderDelay = 0)
        assertFalse(timestamps.decodeOrder)
    }

    @Test
    fun `跳转后时间变早不算往回走`() {
        val timestamps = FrameTimestamps(decodeOrder = false)
        timestamps.onOutput(slot(100), reorderDelay = 0)
        timestamps.reset()
        timestamps.onOutput(slot(10), reorderDelay = 0)
        timestamps.reset()
        timestamps.onOutput(slot(5), reorderDelay = 0)
        assertFalse(timestamps.decodeOrder)
    }

    @Test
    fun `流结束后剩下的帧没有时间，接着上一帧排`() {
        val timestamps = FrameTimestamps(decodeOrder = true)
        (0..2).forEach { timestamps.onInput(slot(it)) }
        assertEquals(slot(1), timestamps.onOutput(slot(2), reorderDelay = 1))
        assertEquals(slot(2), timestamps.onOutput(NO_TIME, reorderDelay = 1))
    }

    @Test
    fun `帧时长取相邻两包时间差的最小值`() {
        val timestamps = FrameTimestamps(decodeOrder = true)
        listOf(0, 1, 3, 4).forEach { timestamps.onInput(slot(it)) }
        assertEquals(frame, timestamps.frameDurationUs)
    }

    @Test
    fun `MKV 里的 VC-1 和 AVI 事先就按解码顺序处理`() {
        assertTrue(FrameTimestamps.isDecodeOrder(MimeTypes.VIDEO_VC1, MimeTypes.VIDEO_MATROSKA))
        assertTrue(FrameTimestamps.isDecodeOrder(MimeTypes.VIDEO_MP4V, MimeTypes.VIDEO_AVI))
        assertFalse(FrameTimestamps.isDecodeOrder(MimeTypes.VIDEO_MP4V, MimeTypes.VIDEO_MATROSKA))
        assertFalse(FrameTimestamps.isDecodeOrder(MimeTypes.VIDEO_MPEG2, MimeTypes.VIDEO_MP2T))
        assertFalse(FrameTimestamps.isDecodeOrder(MimeTypes.VIDEO_H264, MimeTypes.VIDEO_MATROSKA))
    }
}
