package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import io.github.gladtbam.koi.core.model.BufferSize
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ParallelReaderTest {
    private val file = ByteArray(100_000) { (it * 31 + it / 251).toByte() }
    private val limits = ParallelLimits(connections = 4, chunkBytes = 4_000)
    private val executor = Executors.newCachedThreadPool()

    @Volatile
    private var wanted = 1

    /** 打开过的连接：从哪里起、读多少。 */
    private val opened: MutableList<Pair<Long, Long?>> = Collections.synchronizedList(mutableListOf())
    private val failures: MutableList<IOException> = Collections.synchronizedList(mutableListOf())
    private val active = AtomicInteger()
    private val mostActive = AtomicInteger()

    /** 有一块读不到以后要几个连接，null 是不变。 */
    private var wantedAfterFailure: Int? = null

    /** 分块从某个位置起读不到；返回读了多少字节以后出错。 */
    private var breakAt: (position: Long, length: Long?) -> Int? = { _, _ -> null }

    /** 这些位置上的连接一直没有数据，直到断开。 */
    private var hangsAt: (position: Long) -> Boolean = { false }

    /** 这些位置上的连接服务器一直不回应，直到断开。 */
    private var silentAt: (position: Long) -> Boolean = { false }

    private inner class Connection(private val start: Long, private val length: Long?) : VideoConnection {
        private var at = start.toInt()
        private val stop = start.toInt() + (length?.toInt() ?: Int.MAX_VALUE / 2)
        private val cancelled = CountDownLatch(1)

        init {
            mostActive.accumulateAndGet(active.incrementAndGet(), ::maxOf)
        }

        override fun open() {
            opened += start to length
            if (silentAt(start)) {
                cancelled.await()
                throw IOException("断开了")
            }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (hangsAt(start)) {
                cancelled.await()
                throw IOException("断开了")
            }
            breakAt(start, this.length)?.let { if (at - start >= it) throw IOException("坏了") }
            if (at >= file.size || at >= stop) return C.RESULT_END_OF_INPUT
            // 每次给的长短不一
            val count = minOf(length, 700 + at % 300, minOf(file.size, stop) - at)
            file.copyInto(buffer, offset, at, at + count)
            at += count
            return count
        }

        override fun cancel() = cancelled.countDown()

        override fun close() {
            active.decrementAndGet()
        }
    }

    private fun reader(from: Long = 0) = ParallelReader(
        first = Connection(from, null).also { it.open() },
        position = from,
        end = file.size.toLong(),
        limits = limits,
        wanted = { wanted },
        connect = ::Connection,
        onChunkFailed = {
            failures += it
            wanted = wantedAfterFailure ?: wanted
        },
        executor = executor,
    )

    /** 读到末尾，每读一次调用 [onRead]。 */
    private fun ParallelReader.readAll(onRead: (total: Int) -> Unit = {}): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(1_500)
        while (true) {
            val read = read(buffer, 3, buffer.size - 3)
            if (read == C.RESULT_END_OF_INPUT) return out.toByteArray()
            assertTrue(read > 0)
            out.write(buffer, 3, read)
            onRead(out.size())
        }
    }

    @After
    fun tearDown() {
        executor.shutdownNow()
    }

    @Test
    fun `跟得上时只用一个连接`() {
        assertArrayEquals(file, reader().readAll())
        assertEquals(listOf<Pair<Long, Long?>>(0L to null), opened)
    }

    @Test
    fun `几个连接同时读，内容和顺序不变，不超过要的个数`() {
        wanted = 4
        val reader = reader(from = 5_000)
        assertArrayEquals(file.copyOfRange(5_000, file.size), reader.readAll())
        reader.close()
        assertTrue(opened.size > 10)
        assertTrue("最多同时 ${mostActive.get()} 个", mostActive.get() in 2..4)
        // 每一块都接着上一块，没有重复
        val chunks = opened.drop(1).sortedBy { it.first }
        assertEquals(9_000L, chunks.first().first)
        chunks.zipWithNext { a, b -> assertEquals(a.first + a.second!!, b.first) }
    }

    @Test
    fun `要的比上限多时按上限`() {
        wanted = 10
        reader().readAll()
        assertTrue(mostActive.get() <= 4)
    }

    @Test
    fun `缓冲够了改回一个连接，读到末尾`() {
        wanted = 3
        val bytes = reader().readAll { total -> if (total > 30_000) wanted = 1 }
        assertArrayEquals(file, bytes)
        val last = opened.last()
        assertEquals(null, last.second)
        assertTrue(last.first > 30_000)
        // 之后没有再打开别的
        assertEquals(1, opened.count { it.second == null && it.first > 0 })
    }

    @Test
    fun `刚要分块又不用了，原来的连接接着读，不重新打开`() {
        wanted = 1
        val reader = reader()
        val head = ByteArray(100)
        reader.read(head, 0, 100)
        assertArrayEquals(file.copyOfRange(100, file.size), reader.readAll())
        assertEquals(1, opened.size)
    }

    @Test
    fun `有一块读不到时从那里起用一个连接接着读`() {
        wanted = 4
        breakAt = { position, length -> if (position == 12_000L && length != null) 1_000 else null }
        wantedAfterFailure = 1
        val bytes = reader().readAll()
        assertArrayEquals(file, bytes)
        assertEquals(1, failures.size)
        // 出错前读到的不浪费。取消了的分块可能这时才走到打开那一步，所以不能看最后打开的是哪个
        val alone = opened.toList().filter { (_, length) -> length == null }.map { it.first }
        assertEquals(2, alone.size)
        assertTrue(alone.last() in 13_000L..16_000L)
    }

    @Test(timeout = 10_000)
    fun `分块时内存不够不会让应用崩溃，改用一个连接`() {
        wanted = 4
        breakAt = { position, length ->
            if (position == 12_000L && length != null) throw OutOfMemoryError() else null
        }
        wantedAfterFailure = 1
        assertArrayEquals(file, reader().readAll())
        assertEquals(1, failures.size)
    }

    @Test
    fun `改回一个连接也读不到时照常报错`() {
        wanted = 4
        breakAt = { position, _ -> if (position >= 12_000L) 0 else null }
        assertThrows(IOException::class.java) { reader().readAll() }
    }

    @Test
    fun `快到末尾时不再分块`() {
        wanted = 4
        val from = file.size - limits.chunkBytes * 3L
        assertArrayEquals(file.copyOfRange(from.toInt(), file.size), reader(from).readAll())
        assertEquals(1, opened.size)
    }

    @Test
    fun `等数据时被中断，马上停下`() = stopsWhenInterrupted { hangsAt = { it >= 4_000L } }

    @Test
    fun `服务器还没回应时被中断，马上停下`() = stopsWhenInterrupted { silentAt = { it >= 4_000L } }

    private fun stopsWhenInterrupted(setUp: () -> Unit) {
        wanted = 4
        setUp()
        val reader = reader()
        var error: Exception? = null
        val loading = thread {
            try {
                reader.readAll()
            } catch (e: IOException) {
                error = e
            }
            reader.close()
        }
        while (loading.state != Thread.State.WAITING && loading.isAlive) Thread.sleep(5)
        loading.interrupt()
        loading.join(5_000)
        assertTrue(error is InterruptedIOException)
        // 关掉以后，挂着的几个连接都断开、关掉，不算出错
        executor.shutdown()
        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(0, active.get())
        assertEquals(emptyList<IOException>(), failures)
    }

    @Test
    fun `低档设备分的块小，连接少`() {
        val low = ParallelLimits.of(DeviceTier.LOW, memoryClass = 96)
        assertEquals(3, low.connections)
        assertTrue(low.maxBytes <= 5 * MIB)
        val high = ParallelLimits.of(DeviceTier.HIGH, memoryClass = 256)
        assertEquals(4, high.connections)
        assertEquals(4 * MIB, high.chunkBytes)
    }

    @Test
    fun `分块、播放缓冲和留着的字体加起来，不超过应用能用的内存`() {
        for (tier in DeviceTier.entries) {
            for (memoryClass in listOf(48, 64, 96, 128, 192, 256, 384, 512)) {
                val limits = ParallelLimits.of(tier, memoryClass)
                val used = limits.maxBytes + PlaybackFonts.maxKeptBytes(memoryClass) + tier.totalBufferMegabytes(
                    BufferSize.AUTO,
                    memoryClass,
                ) * MIB
                // 应用自己在小内存的设备上约 14 MB，别的设备上约 30 MB
                val rest = memoryClass * MIB.toLong() - used
                assertTrue("$tier $memoryClass: ${rest / MIB} MB", rest >= (if (memoryClass <= 64) 16 else 32) * MIB)
            }
        }
    }

    @Test
    fun `服务器转码时，下载中的字体、播放缓冲和留着的字体加起来，不超过应用能用的内存`() {
        for (tier in DeviceTier.entries) {
            for (memoryClass in listOf(48, 64, 96, 128, 192, 256, 384, 512)) {
                val used = SubtitleFontLoader.heapBytes(memoryClass) + PlaybackFonts.maxKeptBytes(memoryClass) +
                    tier.totalBufferMegabytes(BufferSize.AUTO, memoryClass) * MIB
                val rest = memoryClass * MIB.toLong() - used
                assertTrue("$tier $memoryClass: ${rest / MIB} MB", rest >= (if (memoryClass <= 64) 16 else 24) * MIB)
            }
        }
    }

    private companion object {
        const val MIB = 1024 * 1024
    }
}
