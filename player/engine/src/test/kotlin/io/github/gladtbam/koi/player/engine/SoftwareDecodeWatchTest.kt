package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoftwareDecodeWatchTest {

    /** 每 2 秒取一次，每次渲染 [rendered] 帧、丢 [dropped] 帧，返回有没有判断成跟不上。 */
    private class Feed(val window: DropWindow, var nowMs: Long = 0) {
        var rendered = 0L
        var dropped = 0L

        fun run(seconds: Int, renderedPer2s: Int, droppedPer2s: Int): Boolean {
            var slow = false
            repeat(seconds / 2) {
                nowMs += 2_000
                rendered += renderedPer2s
                dropped += droppedPer2s
                slow = window.add(nowMs, rendered, dropped) || slow
            }
            return slow
        }
    }

    @Test
    fun `开始后 10 秒内丢帧不算，之后 30 秒内丢帧超过 5% 才算跟不上`() {
        val window = DropWindow().apply { reset(0) }
        val feed = Feed(window)
        // 起播时丢得很厉害，不算
        assertFalse(feed.run(10, renderedPer2s = 10, droppedPer2s = 38))
        // 之后每 2 秒 48 帧里丢 2 帧（约 4%），不算
        assertFalse(feed.run(60, renderedPer2s = 46, droppedPer2s = 2))
        // 丢到约 8%：最近 30 秒里丢帧超过 5% 时算，这里是 8 秒后
        assertFalse(feed.run(6, renderedPer2s = 44, droppedPer2s = 4))
        assertTrue(feed.run(2, renderedPer2s = 44, droppedPer2s = 4))
    }

    @Test
    fun `跳转、暂停后继续都从头算，计数变小时（换了解码器）重新取起点`() {
        val window = DropWindow().apply { reset(0) }
        val feed = Feed(window)
        assertFalse(feed.run(28, renderedPer2s = 40, droppedPer2s = 8))
        // 快满 30 秒时跳转了
        window.reset(feed.nowMs)
        assertFalse(feed.run(38, renderedPer2s = 40, droppedPer2s = 8))
        assertTrue(feed.run(4, renderedPer2s = 40, droppedPer2s = 8))

        val fresh = DropWindow().apply { reset(0) }
        val other = Feed(fresh)
        assertFalse(other.run(30, renderedPer2s = 40, droppedPer2s = 8))
        other.rendered = 0
        other.dropped = 0
        // 计数从头算，起点要重新取
        assertFalse(other.run(28, renderedPer2s = 40, droppedPer2s = 8))
        assertTrue(other.run(4, renderedPer2s = 40, droppedPer2s = 8))
    }

    @Test
    fun `没开始计算时不判断`() {
        val feed = Feed(DropWindow())
        assertFalse(feed.run(120, renderedPer2s = 1, droppedPer2s = 47))
    }

    @Test
    fun `按编码和分辨率档位记，720p 及以下一档，其余一档`() {
        assertEquals("video/wvc1@1080", SoftwareDecodeKey.of("video/wvc1", 1080))
        assertEquals("video/wvc1@720", SoftwareDecodeKey.of("video/wvc1", 720))
        assertEquals("video/avc@720", SoftwareDecodeKey.of("video/avc", 480))
        assertEquals("video/avc@1080", SoftwareDecodeKey.of("video/avc", 816))
        // 不知道高度时按高的一档
        assertEquals("video/avc@1080", SoftwareDecodeKey.of("video/avc", 0))
    }
}
