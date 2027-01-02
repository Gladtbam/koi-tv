package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiskBufferTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val threads = Executors.newCachedThreadPool()
    private val file = Random(1).nextBytes(100_000)

    /** 每次连接从哪里开始。 */
    private val connections = CopyOnWriteArrayList<Long>()

    @Volatile
    private var served = 0L

    /** 下载到这个位置时出错。 */
    @Volatile
    private var breaksAt = Long.MAX_VALUE

    @Volatile
    private var seekable = true

    /** 网络卡住，放开以后才读得到。 */
    @Volatile
    private var stall: CountDownLatch? = null

    /** 下载到这个位置以后才卡住。 */
    @Volatile
    private var stallsAt = 0L
    private val stalled = AtomicInteger()

    @Volatile
    private var outOfMemory = false

    private inner class Download(private var position: Long) : VideoDownload {
        override fun open(): Long? {
            connections += position
            return file.size.toLong().takeIf { seekable }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            stall?.takeIf { position >= stallsAt }?.let {
                stalled.incrementAndGet()
                it.await()
            }
            if (outOfMemory) throw OutOfMemoryError()
            if (position >= breaksAt) throw IOException("断开了")
            val count = minOf(length, MAX_READ, file.size - position.toInt())
            if (count == 0) return C.RESULT_END_OF_INPUT
            file.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
            position += count
            served += count
            return count
        }

        override fun close() = Unit
    }

    @Volatile
    private var available = Long.MAX_VALUE
    private lateinit var storage: BufferStorage

    private fun buffer(slots: Int = 200, retryDelay: Long = 1): DiskBuffer {
        storage = BufferStorage(folder.root, slots, slotBytes = 1000) { available }
        return DiskBuffer(storage, ::Download, threads, retryDelay = { retryDelay }).also { opened += it }
    }

    private val opened = mutableListOf<DiskBuffer>()

    @After
    fun close() {
        opened.forEach(DiskBuffer::close)
        threads.shutdown()
        assertTrue("下载的线程没有停", threads.awaitTermination(5, TimeUnit.SECONDS))
    }

    /** 从 [from] 读 [count] 字节，和原文件比对。 */
    private fun DiskBuffer.check(from: Int, count: Int = file.size - from) {
        assertEquals(file.size.toLong(), open(from.toLong()))
        checkNext(from, count)
    }

    private fun DiskBuffer.checkNext(from: Int, count: Int) {
        val bytes = ByteArray(count)
        var done = 0
        while (done < count) done += checkNotNull(read(bytes, done, count - done))
        assertArrayEquals(file.copyOfRange(from, from + count), bytes)
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition()) {
            assertTrue(what, System.nanoTime() < deadline)
            Thread.sleep(1)
        }
    }

    private fun DiskBuffer.bytesAhead() = Math.round(shareAhead * file.size).toInt()

    @Test
    fun `从头读到尾只连一次，内容一样`() {
        val buffer = buffer()
        buffer.check(0)
        assertEquals(C.RESULT_END_OF_INPUT, buffer.read(ByteArray(10), 0, 10))
        assertEquals(listOf(0L), connections)
        assertEquals(0, folder.root.listFiles().orEmpty().size)
    }

    @Test
    fun `播放器不读时也一直往后下载，读的时候不用再连`() {
        val buffer = buffer()
        buffer.check(0, 10)
        waitUntil("没有下载完") { buffer.bytesAhead() == file.size - 10 }
        breaksAt = 0
        buffer.check(50_000)
        assertEquals(1, connections.size)
    }

    @Test
    fun `存满四分之三就断开，读掉一些再接着下载`() {
        val buffer = buffer(slots = 40)
        buffer.check(0, 10)
        waitUntil("没有存满") { buffer.bytesAhead() >= 29_000 }
        Thread.sleep(20)
        assertTrue("存多了：${buffer.bytesAhead()}", buffer.bytesAhead() <= 30_000)
        buffer.checkNext(10, 3000)
        Thread.sleep(20)
        assertEquals("空出一点就连了", 1, connections.size)
        buffer.checkNext(3010, file.size - 3010)
        assertTrue("连了 ${connections.size} 次", connections.size in 2..20)
        assertEquals("有的重复下载了", file.size.toLong(), served)
    }

    @Test
    fun `存满了、下完了都不算还在下载`() {
        val released = CountDownLatch(1)
        stall = released
        val buffer = buffer(slots = 40)
        buffer.open(0)
        assertTrue(buffer.isFilling)
        released.countDown()
        waitUntil("存满了还说在下载") { !buffer.isFilling }
        assertTrue(buffer.bytesAhead() >= 29_000)
        buffer.checkNext(0, file.size - 20_000)
        // 刚读掉这些时，等地方的线程可能还没醒，也不算在下载：先等它下完
        waitUntil("没有下载完") { buffer.bytesAhead() == 20_000 }
        waitUntil("下完了还说在下载") { !buffer.isFilling }
    }

    @Test
    fun `退回播过的地方不用重新下载`() {
        val buffer = buffer(slots = 40)
        buffer.check(0, 50_000)
        // 存满断开以后，空出 8 格才接着下载：停在这里时往后的可能还差几格才满
        waitUntil("后面没有存多少") { buffer.bytesAhead() >= 20_000 }
        breaksAt = 0
        buffer.check(42_000, 20_000)
    }

    @Test
    fun `跳到没有的地方时从那里下载，跳回来还有，中间的空缺只补一次`() {
        val buffer = buffer()
        breaksAt = 20_000
        buffer.check(0, 19_000)
        breaksAt = Long.MAX_VALUE
        buffer.check(90_500, 1000)
        waitUntil("后面没有下载完") { buffer.bytesAhead() == file.size - 91_500 }
        buffer.check(5_000)
        // 跳走时正读着的那一点不要了，跳了两次
        assertTrue("下载了 $served 字节", served - file.size in 0..2 * MAX_READ)
    }

    @Test(timeout = 20_000)
    fun `跳走又跳回同一个地方，碰到还留着的就接着用，不重复下载，也不会不停重连`() {
        for (elsewhere in listOf(8, 12, 17, 20, 25)) {
            breaksAt = Long.MAX_VALUE
            val buffer = buffer(slots = 40, retryDelay = 60_000)
            buffer.check(0, 10)
            waitUntil("没有存满") { buffer.bytesAhead() >= 29_900 }
            // 在别处存这么多块：空着的 10 格不够时丢掉前面的，出错的那一块也先占过一格
            breaksAt = 60_000L + elsewhere * 1000
            buffer.open(60_000)
            waitUntil("别处没有下载") { buffer.bytesAhead() == elsewhere * 1000 }
            connections.clear()
            served = 0
            buffer.check(0, 10)
            waitUntil("没有再存满：${buffer.bytesAhead()}") { buffer.bytesAhead() >= 29_900 }
            Thread.sleep(20)
            assertTrue("$elsewhere 块：连了 ${connections.size} 次", connections.size <= 1)
            assertEquals("$elsewhere 块", maxOf(0, elsewhere + 1 - 10) * 1000L, served)
            breaksAt = Long.MAX_VALUE
            buffer.check(0)
            buffer.close()
        }
    }

    @Test(timeout = 20_000)
    fun `网络卡住时跳走又跳回来，原来那个连接后来读到的不占着地方`() {
        val buffer = buffer(slots = 12)
        buffer.check(99_000, 10)
        repeat(10) { round ->
            val gate = CountDownLatch(1)
            stalled.set(0)
            stall = gate
            val from = round * 7_000L
            // 中间那次不能跳到整块的开头：上一轮的下载存满后可能正好停在那里，就不用再连
            for ((index, position) in listOf(from, from + 3_500, from).withIndex()) {
                buffer.open(position)
                waitUntil("没有开始下载") { stalled.get() > index }
            }
            stall = null
            gate.countDown()
            buffer.checkNext(from.toInt(), 1_000)
        }
        val before = connections.size
        buffer.check(0)
        assertTrue("连了 ${connections.size - before} 次", connections.size - before < 60)
    }

    @Test
    fun `下载时内存不够不会让应用崩溃，当作出错重试`() {
        val buffer = buffer()
        // 先只能下到一半：机器忙时，下面还没说内存不够，后面的可能就已经下完了
        breaksAt = 50_000
        buffer.check(0, 10)
        outOfMemory = true
        buffer.open(80_000)
        waitUntil("没有重试") { connections.count { it >= 80_000 } > 2 }
        breaksAt = Long.MAX_VALUE
        outOfMemory = false
        buffer.check(80_000)
    }

    @Test
    fun `到处乱跳，读到的都对`() {
        val random = Random(7)
        val buffer = buffer(slots = 12)
        repeat(300) {
            val from = random.nextInt(file.size)
            buffer.check(from, random.nextInt(0, minOf(file.size - from, 6000) + 1))
        }
        buffer.check(0)
    }

    @Test
    fun `读到出错的地方时把错误交给播放器，再打开时接着下载`() {
        val buffer = buffer(retryDelay = 60_000)
        breaksAt = 30_000
        val error = assertThrows(IOException::class.java) { buffer.check(0) }
        assertEquals("断开了", error.message)
        breaksAt = Long.MAX_VALUE
        buffer.check(25_000)
        assertEquals(file.size.toLong(), served)
    }

    @Test
    fun `播放器还有得读时出错，自己重试`() {
        val buffer = buffer()
        breaksAt = 30_000
        buffer.check(0, 10)
        waitUntil("没有重试") { connections.size > 3 }
        breaksAt = Long.MAX_VALUE
        buffer.checkNext(10, file.size - 10)
        assertEquals(file.size.toLong(), served)
    }

    @Test
    fun `一开始就连不上时照实报错`() {
        breaksAt = 0
        val buffer = buffer()
        assertThrows(IOException::class.java) { buffer.check(0) }
        // 打开过一次，长度已经知道了
        breaksAt = Long.MAX_VALUE
        buffer.check(0)
    }

    @Test
    fun `服务器不让从中间读时不存`() {
        seekable = false
        assertNull(buffer().open(0))
    }

    @Test
    fun `存储空间读写不了时让播放器自己读`() {
        val buffer = buffer()
        buffer.check(0, 10)
        storage.close()
        val bytes = ByteArray(1000)
        waitUntil("还在从坏了的存储空间里读") { buffer.read(bytes, 0, bytes.size) == null }
        assertNull(buffer.open(0))
    }

    @Test
    fun `等下载的时候可以中断，之后还能用`() {
        val buffer = buffer()
        val gate = CountDownLatch(1).also { stall = it }
        assertEquals(file.size.toLong(), buffer.open(0))
        var error: Throwable? = null
        val reader = Thread { error = runCatching { buffer.read(ByteArray(10), 0, 10) }.exceptionOrNull() }
        try {
            reader.start()
            waitUntil("没有等着") { reader.state == Thread.State.WAITING }
            reader.interrupt()
            reader.join(5000)
        } finally {
            stall = null
            gate.countDown()
        }
        assertTrue("中断后得到的是 $error", error is InterruptedIOException)
        buffer.check(4_000)
    }

    @Test
    fun `途中存储空间不多了就不再占更多，已经占着的接着用`() {
        val buffer = buffer()
        buffer.check(0, 10)
        waitUntil("没有开始存") { buffer.bytesAhead() >= 12_000 }
        available = 0
        buffer.checkNext(10, file.size - 10)
        assertEquals(file.size.toLong(), served)
    }

    @Test
    fun `一开始就没有空间时让播放器自己读`() {
        available = 0
        val buffer = buffer()
        buffer.open(0)
        assertNull(buffer.read(ByteArray(10), 0, 10))
    }

    @Test
    fun `拔掉 U 盘时马上关掉文件，等着的播放器改为自己去读`() {
        val buffer = buffer()
        // 下载的线程卡在网络上，播放器等着它。先定好从哪里卡住：读完开头再定的话，可能已经全下载完了
        stallsAt = 50_000
        stall = CountDownLatch(1)
        buffer.check(0, 10)
        buffer.open(90_000)
        val result = threads.submit<Int?> { buffer.read(ByteArray(10), 0, 10) }
        waitUntil("没有卡住") { stalled.get() > 0 }
        buffer.abandon()
        assertNull(result.get(2, TimeUnit.SECONDS))
        // 网络还卡着，文件已经关了
        assertThrows(IOException::class.java) { storage.write(0, 0, ByteArray(1), 1) }
        assertNull(buffer.open(0))
        stall?.countDown()
    }

    @Test
    fun `写得比下载还慢、播放器在等时，不再用存储空间`() {
        val size = 12L * 1024 * 1024
        val consumed = AtomicLong()

        // 播放器读完前面的、开始等了才给下一段
        class Starved(private var position: Long) : VideoDownload {
            override fun open() = size

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                while (consumed.get() < position) Thread.yield()
                Thread.sleep(1)
                position += length
                return length
            }

            override fun close() = Unit
        }
        // 每一段看三次时间：开始下载、下载完、写完。只有写入花时间，64 KB 要 300 毫秒
        val looks = AtomicInteger()
        val clock = AtomicLong()
        storage = BufferStorage(folder.root, 200, slotBytes = 64 * 1024) { available }
        val buffer = DiskBuffer(storage, ::Starved, threads, nanoTime = {
            if (looks.incrementAndGet() % 3 == 0) clock.addAndGet(300_000_000) else clock.get()
        }).also { opened += it }
        buffer.open(0)
        val bytes = ByteArray(64 * 1024)
        while (true) consumed.addAndGet((buffer.read(bytes, 0, bytes.size) ?: break).toLong())
        assertTrue("读了 $consumed 字节", consumed.get() in 1 until size)
    }

    @Test
    fun `U 盘上的文件用完才删，拔盘留下的下次清掉`() {
        val left = folder.newFile("video-left.tmp")
        fun files() = folder.root.listFiles().orEmpty().toList()
        // 量空间之前就清掉，不然小的 U 盘被它占满，量出来是 0
        TemporaryFiles.makeRoom(folder.root)
        assertFalse(left.exists())
        val first = BufferStorage(folder.root, 2, slotBytes = 1000, removable = true) { available }
        // 另一个视频同时在用的不能删
        TemporaryFiles.makeRoom(folder.root)
        assertEquals(1, files().size)
        val second = BufferStorage(folder.root, 2, slotBytes = 1000, removable = true) { available }
        assertEquals(2, files().size)
        val bytes = byteArrayOf(1, 2, 3)
        first.write(1, 5, bytes, 3)
        assertArrayEquals(bytes, ByteArray(3).also { first.read(1, 5, it, 0, 3) })
        first.close()
        assertEquals(1, files().size)
        second.close()
        assertEquals(0, files().size)
    }

    @Test
    fun `按可用空间定占多少`() {
        val gib = 1024L * 1024 * 1024
        assertEquals(4 * gib - BufferStorage.SLOT_BYTES, BufferStorage.capacity(100 * gib))
        assertEquals(gib, BufferStorage.capacity(3 * gib))
        assertEquals(0L, BufferStorage.capacity(gib + gib / 4))
        assertEquals(0L, BufferStorage.capacity(0))
        // U 盘不用给系统留地方，空着的都能用
        assertEquals(gib - 32L * 1024 * 1024, BufferStorage.capacity(gib, removable = true))
        assertEquals(4 * gib - BufferStorage.SLOT_BYTES, BufferStorage.capacity(100 * gib, removable = true))
        assertEquals(0L, BufferStorage.capacity(200L * 1024 * 1024, removable = true))
    }

    @Test
    fun `接着放下一集时，等上一集的文件让出地方再量空间`() {
        val tasks = LinkedBlockingQueue<Runnable>()
        val storage = BufferStorage(folder.root, 2, slotBytes = 1000, removable = true) { available }
        storage.closeOn(tasks::add)
        storage.closeOn(tasks::add)
        assertEquals(1, tasks.size)
        // 还没关好：等一会儿，等不到就不等了
        TemporaryFiles.makeRoom(folder.root, maxMillis = 20)
        assertEquals(1, folder.root.listFiles().orEmpty().size)

        val next = threads.submit<Int> {
            TemporaryFiles.makeRoom(folder.root)
            folder.root.listFiles().orEmpty().size
        }
        assertThrows(TimeoutException::class.java) { next.get(50, TimeUnit.MILLISECONDS) }
        tasks.take().run()
        assertEquals(0, next.get(2, TimeUnit.SECONDS))
    }

    @Test
    fun `等旧文件让出地方时可以中断`() {
        val tasks = LinkedBlockingQueue<Runnable>()
        BufferStorage(folder.root, 2, slotBytes = 1000) { available }.closeOn(tasks::add)
        var error: Throwable? = null
        val waiting = Thread { error = runCatching { TemporaryFiles.makeRoom(folder.root) }.exceptionOrNull() }
        waiting.start()
        waitUntil("没有等着") { waiting.state == Thread.State.TIMED_WAITING }
        waiting.interrupt()
        waiting.join(2_000)
        assertTrue("中断后得到的是 $error", error is InterruptedIOException)
        tasks.take().run()
        TemporaryFiles.makeRoom(folder.root)
    }

    @Test
    fun `关文件很慢时，问缓冲了多少不用等`() {
        val tasks = LinkedBlockingQueue<Runnable>()
        storage = BufferStorage(folder.root, 200, slotBytes = 1000) { available }
        val closing = AtomicBoolean()
        // 下载照常开线程，关文件的那一次先留着不做
        val buffer = DiskBuffer(storage, ::Download, { if (closing.get()) tasks.add(it) else threads.execute(it) })
            .also { opened += it }
        buffer.check(0, 10)
        waitUntil("没有下载完") { buffer.bytesAhead() == file.size - 10 }
        closing.set(true)
        buffer.close()
        assertEquals(1, tasks.size)
        buffer.shareAhead
        assertThrows(IOException::class.java) { buffer.read(ByteArray(10), 0, 10) }
        tasks.take().run()
        assertThrows(IOException::class.java) { storage.write(0, 0, ByteArray(1), 1) }
    }

    private companion object {
        const val MAX_READ = 700
    }
}
