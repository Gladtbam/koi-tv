package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleFrameQueueTest {

    private class FakeFrame(override val bytes: Long) : SharedFrame {
        var refs = 1

        override fun retain() {
            refs++
        }

        override fun release() {
            refs--
        }
    }

    private val queue = SubtitleFrameQueue<FakeFrame>()

    @Test
    fun `按误差范围取出对应的帧`() {
        val a = FakeFrame(100)
        val b = FakeFrame(200)
        queue.add(41_000, a)
        queue.add(83_000, b)
        // 预测的是 83_000，实际来的是 83_417
        assertNull(queue.take(62_000, toleranceUs = 10_000))
        assertSame(b, queue.take(83_417, toleranceUs = 10_000))
        // 过时的 a 被丢掉并释放，b 的引用交给了调用方
        assertEquals(0, a.refs)
        assertEquals(1, b.refs)
        assertEquals(0, queue.size)
    }

    @Test
    fun `队首比要的晚时不取`() {
        queue.add(100_000, FakeFrame(1))
        assertNull(queue.take(40_000, toleranceUs = 10_000))
        assertEquals(1, queue.size)
    }

    @Test
    fun `共用的帧只算一次字节`() {
        val a = FakeFrame(100)
        val b = FakeFrame(50)
        queue.add(1, a)
        a.retain()
        queue.add(2, a)
        queue.add(3, b)
        assertEquals(150, queue.bytes)
        assertSame(a, queue.take(1, toleranceUs = 0))
        assertEquals(150, queue.bytes)
        assertSame(a, queue.take(2, toleranceUs = 0))
        assertEquals(50, queue.bytes)
        assertEquals(2, a.refs)
    }

    @Test
    fun `清空时释放所有引用`() {
        val a = FakeFrame(10)
        val b = FakeFrame(20)
        queue.add(1, a)
        a.retain()
        queue.add(2, a)
        queue.add(3, b)
        queue.clear()
        assertEquals(0, a.refs)
        assertEquals(0, b.refs)
        assertEquals(0, queue.bytes)
        assertEquals(C.TIME_UNSET, queue.lastPtsUs)
    }

    @Test
    fun `时间必须递增`() {
        queue.add(10, FakeFrame(1))
        val error = runCatching { queue.add(10, FakeFrame(1)) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }
}
