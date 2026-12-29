package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.upstream.Allocator
import io.github.gladtbam.koi.core.model.BufferSize
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackBufferTest {

    /** 一秒占多少 MB 由 [rate] 定、内存能放 [total] MB、每隔 [gop] 秒一个关键帧的片子，从 [start] 秒开始播。 */
    private inner class Film(
        private val total: Int,
        private val start: Int = 0,
        private val gop: Int = 1,
        private val rate: (Int) -> Double,
    ) {
        private val back = BackBuffer(mib(total.toDouble())).apply { restart(seconds(start)) }
        private var buffered = start
        private var first = start
        private var now = start

        val ahead get() = buffered - now
        val kept get() = now - first

        private fun megabytes(from: Int, until: Int) = (from until until).sumOf { rate(it) }

        /** 播到 [until] 秒，每秒最多读进来 [perSecond] 秒的内容。 */
        fun playUntil(until: Int, perSecond: Int = 100, check: () -> Unit = {}) {
            while (now < until) {
                now++
                repeat(perSecond) { if (megabytes(first, buffered) < total) buffered++ }
                val held = megabytes(first, buffered)
                val before = (back.discardBeforeUs(seconds(now), seconds(buffered), mib(held)) / 1_000_000).toInt()
                val starved = back.isStarved(seconds(now), seconds(buffered), mib(held))
                first = maxOf(first, if (starved) before else (before / gop) * gop)
                back.onDiscarded(mib(held - megabytes(first, buffered)))
                check()
            }
        }
    }

    private fun seconds(count: Int) = count * 1_000_000L

    private fun mib(count: Double) = (count * 1024 * 1024).toInt()

    @Test
    fun `码率低时留满三十秒`() {
        val film = Film(total = 48) { 0.4 }
        film.playUntil(100)
        assertEquals(30, film.kept)
        assertTrue(film.ahead > 80)
    }

    @Test
    fun `内存刚好时，前面二十秒以后先留播过的十五秒`() {
        // 11 Mbps 左右，一共放得下 36 秒
        val film = Film(total = 48) { 1.35 }
        film.playUntil(60)
        film.playUntil(300) {
            assertTrue("后面 ${film.kept} 秒", film.kept in 14..16)
            assertTrue("前面 ${film.ahead} 秒", film.ahead >= 19)
        }
    }

    @Test
    fun `内存小的盒子上也能后退十秒`() {
        val film = Film(total = 32) { 1.0 }
        film.playUntil(60)
        film.playUntil(300) {
            assertTrue("后面 ${film.kept} 秒", film.kept in 11..13)
            assertTrue("前面 ${film.ahead} 秒", film.ahead >= 19)
        }
    }

    @Test
    fun `码率太高时内存都给前面`() {
        val film = Film(total = 48) { 7.5 }
        film.playUntil(60)
        assertTrue(film.kept <= 1)
        assertTrue(film.ahead >= 5)
    }

    @Test
    fun `播过的码率很高、前面很低时，按播过的实际占多少算`() {
        val film = Film(total = 48) { if (it < 100) 3.0 else 0.5 }
        film.playUntil(99)
        film.playUntil(130) { assertTrue("前面 ${film.ahead} 秒", film.ahead >= 10) }
    }

    @Test
    fun `关键帧隔得远时，前面也不会用光`() {
        val film = Film(total = 32, gop = 10) { 1.3 }
        film.playUntil(30)
        film.playUntil(300) { assertTrue("前面 ${film.ahead} 秒", film.ahead >= 9) }
    }

    @Test
    fun `一个关键帧到下一个之间就比内存大时，照样能一直放下去`() {
        // 33 Mbps、每隔 10 秒一个关键帧，32 MB 只放得下 8 秒
        val film = Film(total = 32, gop = 10) { 4.0 }
        film.playUntil(300) { assertTrue("前面 ${film.ahead} 秒", film.ahead >= 3) }
        // 高到前面只放得下 1 秒的也一样
        val huge = Film(total = 16, gop = 10) { 12.0 }
        huge.playUntil(300) { assertTrue("前面 ${huge.ahead} 秒", huge.ahead >= 1) }
    }

    @Test
    fun `网慢时前面也少，但内存没占满，照样留着`() {
        val film = Film(total = 48) { 1.0 }
        film.playUntil(60, perSecond = 1)
        assertTrue(film.ahead <= 1)
        assertEquals(18, film.kept)
    }

    @Test
    fun `读完整个片子后留满三十秒`() {
        val back = BackBuffer(mib(48.0)).apply { restart(0) }
        assertEquals(seconds(70), back.discardBeforeUs(seconds(100), C.TIME_END_OF_SOURCE, mib(48.0)))
    }

    private val asked = mutableListOf<String>()
    private var buffered = 0L
    private val period = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MediaPeriod::class.java)) {
            _,
            method,
            args,
        ->
        when (method.name) {
            "seekToUs" -> args[0]
            "discardBuffer" -> asked += "丢掉 ${(args[0] as Long) / 1_000_000} 秒之前，从关键帧留 ${args[1]}"
            "getBufferedPositionUs" -> buffered
            else -> error("没想到会调用 ${method.name}")
        }
    } as MediaPeriod

    private var allocated = 0
    private val allocator = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Allocator::class.java)) { _, _, _ ->
        allocated
    } as Allocator

    @Test
    fun `跳到没有读过的地方后重新算，退回内存里有的地方时接着算`() {
        val wrapped = BackBufferPeriod(period, allocator, BackBuffer(mib(48.0)))
        // 没有在内存里：清空了，从 1000 秒重新读
        buffered = seconds(1000)
        wrapped.seekToUs(seconds(1000))
        // 又读了 40 秒，每秒 1 MB
        buffered = seconds(1040)
        allocated = mib(40.0)
        wrapped.discardBuffer(seconds(1015), false)
        wrapped.seekToUs(seconds(1005))
        // 要是当成从 1005 秒重新读的，会算成每秒 1.14 MB，只留 15 秒
        wrapped.discardBuffer(seconds(1005), false)
        assertEquals(listOf("丢掉 997 秒之前，从关键帧留 true", "丢掉 987 秒之前，从关键帧留 true"), asked)
    }

    @Test
    fun `占满了、前面又快放完时，不为了留关键帧而一点都丢不掉`() {
        val wrapped = BackBufferPeriod(period, allocator, BackBuffer(mib(32.0)))
        wrapped.seekToUs(0)
        buffered = seconds(8)
        allocated = mib(32.0)
        wrapped.discardBuffer(seconds(2), true)
        wrapped.discardBuffer(seconds(4), true)
        assertEquals(listOf("丢掉 2 秒之前，从关键帧留 true", "丢掉 4 秒之前，从关键帧留 false"), asked)
    }

    @Test
    fun `内存够时为播过的多给一半，不够时从缓冲里分`() {
        assertEquals(48, DeviceTier.LOW.totalBufferMegabytes(BufferSize.AUTO, 192))
        assertEquals(96, DeviceTier.HIGH.totalBufferMegabytes(BufferSize.AUTO, 256))
        // 1 GB 的盒子
        assertEquals(32, DeviceTier.LOW.totalBufferMegabytes(BufferSize.AUTO, 96))
        assertEquals(16, DeviceTier.LOW.totalBufferMegabytes(BufferSize.AUTO, 48))
        // 已经选了最大
        assertEquals(64, DeviceTier.LOW.totalBufferMegabytes(BufferSize.MAX, 192))
        // 这台设备上没有的档按自动
        assertEquals(32, DeviceTier.LOW.totalBufferMegabytes(BufferSize.MAX, 96))
    }

    @Test
    fun `总共占的不超过设置里能选的最大一档`() {
        for (tier in DeviceTier.entries) {
            for (memoryClass in 32..1024) {
                val largest = tier.bufferSizes(memoryClass).values.max()
                for (size in BufferSize.entries) {
                    val total = tier.totalBufferMegabytes(size, memoryClass)
                    assertTrue(total <= maxOf(largest, minOf(memoryClass / 2, memoryClass - 96)))
                }
            }
        }
    }
}
