package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.DataReader
import java.io.Closeable
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.Executor
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** 读视频的一个连接。 */
internal interface VideoConnection :
    DataReader,
    Closeable {
    /** 连上，等服务器回应。 */
    @Throws(IOException::class)
    fun open()

    /** 断开，让正在连接或等数据的线程马上停下。可以在别的线程上调用，[close] 仍由用它的线程调。 */
    fun cancel()
}

/** 分块读时每块多大、最多几个连接。块先放在内存里，低档设备的内存小，块也小。 */
internal data class ParallelLimits(val connections: Int, val chunkBytes: Int) {
    /** 一共留着几块：正在读的，另加两块读完了在等前面的，这样先读完的连接不用闲着。 */
    fun window(connections: Int): Int = connections + 2

    val maxBytes: Int get() = window(connections) * chunkBytes

    companion object {
        private const val MIB = 1024 * 1024

        /** 分块总共最多用 Java 内存上限的几分之一。 */
        private const val MEMORY_SHARE = 9

        /** [memoryClass] 是系统给每个应用的 Java 内存上限（MB）：配置高的电视也可能只给 96，块要跟着小。 */
        fun of(tier: DeviceTier, memoryClass: Int): ParallelLimits {
            val (connections, megabytes) = when (tier) {
                DeviceTier.HIGH -> 4 to 4
                DeviceTier.MID -> 4 to 2
                DeviceTier.LOW -> 3 to 1
            }
            val limits = ParallelLimits(connections, megabytes * MIB)
            val affordable = memoryClass / MEMORY_SHARE / limits.window(connections)
            return limits.copy(chunkBytes = minOf(megabytes, affordable).coerceAtLeast(1) * MIB)
        }
    }
}

/**
 * 按顺序读一个文件，从 [position] 到 [end]。平时只用 [first] 这一个已经打开的连接；[wanted] 说要几个时，它读到下一块的开头为止，
 * 后面的分块由几个连接同时读，再按顺序交出去。[wanted] 回到 1 时，把已经在读的几块用完，再用一个连接接着读。
 *
 * 哪一块读不到都不算出错：通知 [onChunkFailed]，从那里起改回一个连接。改回以后还是读不到，才按平时的出错处理。
 *
 * [read] 和 [close] 只在加载线程上用，它可以随时被中断。
 */
internal class ParallelReader(
    first: VideoConnection,
    private var position: Long,
    private val end: Long,
    private val limits: ParallelLimits,
    private val wanted: () -> Int,
    /** 准备一个连接，还不打开：从哪个位置起，读多少字节；null 是一直读到文件末尾。 */
    private val connect: (position: Long, length: Long?) -> VideoConnection,
    private val onChunkFailed: (IOException) -> Unit,
    private val executor: Executor,
) : DataReader,
    Closeable {
    private val lock = ReentrantLock()

    /** 哪一块多了数据，或者出错了。 */
    private val changed = lock.newCondition()

    /** 一个连接读的时候用它；全部分块读时为 null。 */
    private var single: VideoConnection? = first

    /** [single] 读到这里为止，后面的归分块。 */
    private var singleEnd = end

    /** 正在读和读完了还没交出去的，按位置排。 */
    private val chunks = ArrayDeque<Chunk>()

    /** 下一块从哪里开始。 */
    private var nextChunk = 0L

    /** 有几个分块的连接还没关，读完了、取消了的也算。拿着锁用。 */
    private var open = 0

    /** 用完的块留着接着用，不每次都分配几 MB。 */
    private val spare = ArrayDeque<ByteArray>()

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (position == end) return C.RESULT_END_OF_INPUT
        schedule()
        val connection = single
        if (connection != null && position < singleEnd) {
            val read = connection.read(buffer, offset, minOf(length.toLong(), singleEnd - position).toInt())
            if (read > 0) position += read
            return read
        }
        if (connection != null) {
            single = null
            connection.close()
        }
        val chunk = chunks.firstOrNull() ?: return readAlone(buffer, offset, length)
        val read = chunk.take(buffer, offset, length)
        if (read == 0) {
            // 这一块没读到，它前面的都已经交出去了
            cancelChunks()
            return readAlone(buffer, offset, length)
        }
        position += read
        if (chunk.isUsedUp) {
            chunks.removeFirst()
            spare += chunk.bytes
        }
        return read
    }

    /** 改用一个连接从现在的位置接着读。 */
    private fun readAlone(buffer: ByteArray, offset: Int, length: Int): Int {
        spare.clear()
        singleEnd = end
        val connection = connect(position, null)
        try {
            connection.open()
        } catch (e: IOException) {
            connection.close()
            throw e
        }
        single = connection
        return read(buffer, offset, length)
    }

    /** 按 [wanted] 开始读后面的几块。 */
    private fun schedule() {
        val count = wanted().coerceAtMost(limits.connections)
        if (count <= 1) {
            // 还没开始分块，不用分了
            if (chunks.isEmpty() && single != null) singleEnd = end
            return
        }
        if (chunks.isEmpty() && singleEnd == end && single != null) {
            // 快读完了，不值得
            if (end - position < limits.chunkBytes.toLong() * WORTHWHILE_CHUNKS) return
            singleEnd = position + limits.chunkBytes
            nextChunk = singleEnd
        }
        val (reading, failed) = lock.withLock { open to chunks.any { it.error != null } }
        if (failed) return
        var free = count - reading - if (single != null) 1 else 0
        while (free > 0 && chunks.size < limits.window(count) && nextChunk < end) {
            val size = minOf(limits.chunkBytes.toLong(), end - nextChunk).toInt()
            val chunk = Chunk(nextChunk, size, spare.removeFirstOrNull() ?: ByteArray(limits.chunkBytes))
            chunks += chunk
            nextChunk += size
            free--
            lock.withLock { open++ }
            executor.execute(chunk)
        }
    }

    private fun cancelChunks() {
        chunks.forEach(Chunk::cancel)
        chunks.clear()
    }

    override fun close() {
        cancelChunks()
        spare.clear()
        val connection = single
        single = null
        connection?.close()
    }

    /** 从 [start] 起的 [size] 字节，在 [executor] 的线程上读。 */
    private inner class Chunk(private val start: Long, private val size: Int, val bytes: ByteArray) : Runnable {
        // 下面这几个都要拿着锁用
        private var filled = 0
        private var connection: VideoConnection? = null
        private var cancelled = false
        var error: IOException? = null
            private set

        /** 交出去多少了。只在加载线程上用。 */
        private var taken = 0
        val isUsedUp: Boolean get() = taken == size

        /** 等到有数据，复制出来；这一块读不到了时返回 0。 */
        fun take(buffer: ByteArray, offset: Int, length: Int): Int {
            val available = lock.withLock {
                try {
                    while (filled == taken && error == null) changed.await()
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException()
                }
                filled - taken
            }
            // 已经读到的那部分不会再变，不用拿着锁复制
            val count = minOf(available, length)
            bytes.copyInto(buffer, offset, taken, taken + count)
            taken += count
            return count
        }

        fun cancel() {
            val connection = lock.withLock {
                cancelled = true
                connection
            }
            connection?.cancel()
        }

        override fun run() {
            try {
                connect(start, size.toLong()).use { opened ->
                    // 打开之前就记下：服务器迟迟不回应时，也能马上断开
                    if (lock.withLock {
                            connection = opened
                            cancelled
                        }
                    ) {
                        return
                    }
                    opened.open()
                    var count = 0
                    while (count < size) {
                        val read = opened.read(bytes, count, minOf(size - count, READ_BYTES))
                        if (read == C.RESULT_END_OF_INPUT) throw IOException("分块提前结束")
                        count += read
                        lock.withLock {
                            if (cancelled) return
                            filled = count
                            changed.signalAll()
                        }
                    }
                }
            } catch (e: IOException) {
                fail(e)
            } catch (e: RuntimeException) {
                // 系统的网络库偶尔抛别的异常，不能让应用崩溃
                fail(IOException(e))
            } catch (e: OutOfMemoryError) {
                // 每个连接自己也要一些内存。这里不是播放器的加载线程，没有人替它接住
                fail(IOException(e))
            } finally {
                lock.withLock { open-- }
            }
        }

        private fun fail(e: IOException) {
            // 数据读全了，只是关连接时出错的不算
            if (lock.withLock { cancelled || filled == size }) return
            // 先通知再记下：记下以后加载线程马上改回一个连接，那时就该知道不能再分块了
            onChunkFailed(e)
            lock.withLock {
                error = e
                changed.signalAll()
            }
        }
    }

    private companion object {
        const val READ_BYTES = 64 * 1024

        /** 至少还有这么多块没读才分块。 */
        const val WORTHWHILE_CHUNKS = 4
    }
}
