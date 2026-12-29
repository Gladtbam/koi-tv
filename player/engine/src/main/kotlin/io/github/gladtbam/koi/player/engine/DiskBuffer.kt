package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.DataReader
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.util.TreeMap
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** 从视频的某个位置一直往后下载的一个连接。 */
internal interface VideoDownload :
    DataReader,
    Closeable {
    /** 连上，返回整个文件有多少字节。不知道长度，或者服务器不让从中间开始读时返回 null。 */
    @Throws(IOException::class)
    fun open(): Long?
}

/**
 * 把正在播的视频提前下载到存储空间里：从播放器要读的位置往后，下满 [storage] 为止，播放器再从这里读。
 * 内存里的缓冲只有几十 MB，码率高时只够几秒；这里能存几分钟，网速忽快忽慢时不卡，暂停时也接着下载。
 *
 * 一块一块地存，每块最多 [BufferStorage.slotBytes]。往后最多占四分之三的地方，其余的留给播过的，后退时不用重新下载；
 * 跳到没下载过的地方时，从那里重新开始，已经有的先留着，要腾地方时离播放位置最远的先丢。
 *
 * [read] 在播放器的加载线程上调用，下载在 [executor] 的线程上，状态都由 [lock] 保护。文件读写不拿着锁：
 * 正在写的一块只有下载它的线程会动，写完的部分不再变。
 */
internal class DiskBuffer(
    private val storage: BufferStorage,
    /** 准备一个从这个位置开始的下载，还不连接。 */
    private val connect: (position: Long) -> VideoDownload,
    private val executor: Executor,
    /** 出错后过多久再试，毫秒。 */
    private val retryDelay: (
        errors: Int,
    ) -> Long = { errors -> (1_000L shl errors.coerceAtMost(5)).coerceAtMost(30_000) },
) : Closeable {
    private val lock = ReentrantLock()

    /** 下载多了、出错了，或者播放器读到了别处。 */
    private val changed = lock.newCondition()

    /** 存着的各块，按在视频里的位置排，互不重叠。 */
    private val pieces = TreeMap<Long, Piece>()
    private val freeSlots = ArrayDeque<Int>()
    private var usedSlots = 0

    /** 最多用几个格子，存储空间不够时比 [BufferStorage.slots] 少。 */
    private var maxSlots = storage.slots

    private var length: Long? = null
    private var unusable = false
    private var closed = false

    /** 播放器读到哪里了。 */
    private var position = 0L

    /** 从 [runStart] 到 [runEnd] 都下载好了，免得每次都从头数一遍。 */
    private var runStart = 0L
    private var runEnd = 0L

    /** 播放器在 [position] 等着，那里还没下载。 */
    private var waiting = false
    private var downloader: Downloader? = null
    private var error: IOException? = null

    /**
     * 播放器从 [position] 开始读。返回整个文件的长度，第一次要等服务器回应。
     * 存不了（见 [VideoDownload.open]，或者存储空间出错）时返回 null，播放器自己去读。
     */
    @Throws(IOException::class)
    fun open(position: Long): Long? = lock.withLock {
        this.position = position
        error = null
        changed.signalAll()
        awaitUntil { unusable || length != null }
        if (unusable) null else length
    }

    /** 从上次读到的地方接着读；存储空间出错、不能再从这里读了时返回 null。 */
    @Throws(IOException::class)
    fun read(buffer: ByteArray, offset: Int, count: Int): Int? {
        if (count == 0) return 0
        val (piece, from, available) = lock.withLock {
            if (closed) throw IOException("播放已经结束")
            if (position == length) return C.RESULT_END_OF_INPUT
            awaitUntil { unusable || pieceAt(position) != null }
            val piece = pieceAt(position)
            if (unusable || piece == null) return null
            piece.readers++
            Triple(piece, (position - piece.start).toInt(), piece.filled)
        }
        val read = minOf(count, available - from)
        val succeeded = try {
            storage.read(piece.slot, from, buffer, offset, read)
            true
        } catch (_: IOException) {
            false
        }
        return lock.withLock {
            piece.readers--
            if (succeeded) position += read else giveUp()
            // 读掉整整一块，可能就有地方接着下载了
            if (position == piece.end) changed.signalAll()
            closeStorageWhenIdle()
            read.takeIf { succeeded }
        }
    }

    /** 从播放器读到的地方往后，已经连着下载了整个文件的几分之几。 */
    val shareAhead: Double
        get() = lock.withLock {
            val total = length ?: return 0.0
            if (unusable || total == 0L) 0.0 else (missingFrom(position) - position) / total.toDouble()
        }

    /** 在主线程上调用，所以不在这里关存储空间里的文件：系统这时才收回那几 GB，慢的要等一阵。 */
    override fun close() = lock.withLock {
        closed = true
        downloader?.cancelled = true
        downloader = null
        changed.signalAll()
        executor.execute { lock.withLock { closeStorageWhenIdle() } }
    }

    private fun giveUp() {
        unusable = true
        downloader?.cancelled = true
        downloader = null
        changed.signalAll()
        closeStorageWhenIdle()
    }

    /** 还有线程在读写时，由最后一个来关。 */
    private var writers = 0

    private fun closeStorageWhenIdle() {
        if ((closed || unusable) && writers == 0 && pieces.values.none { it.readers > 0 }) storage.close()
    }

    /** 等到 [ready]，途中保证有人在下载 [position] 往后的第一段空缺；下载不了时把错误交给播放器，由它决定重试多久。 */
    private inline fun awaitUntil(ready: () -> Boolean) {
        try {
            while (!ready()) {
                if (!waiting) {
                    waiting = true
                    changed.signalAll()
                }
                if (closed) throw IOException("播放已经结束")
                error?.let { failure ->
                    error = null
                    throw failure
                }
                keepDownloading()
                try {
                    changed.await()
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException()
                }
            }
        } finally {
            waiting = false
        }
        keepDownloading()
    }

    /**
     * 正在下载的不是播放器接下来要的，就换一个。原来那个不等它：它可能卡在网络上，回来发现作废了会自己结束。
     * 内存不够、开不了线程时抛 [OutOfMemoryError]。
     */
    private fun keepDownloading() {
        if (closed || unusable) return
        val wanted = missingFrom(position)
        if (wanted == length) return
        val current = downloader
        if (current != null && current.position == wanted) return
        current?.cancelled = true
        downloader = null
        val next = Downloader(wanted)
        executor.execute(next)
        // 开起来了才算：它一开始就要等锁，不会在这之前结束
        writers++
        downloader = next
        changed.signalAll()
    }

    private fun pieceAt(position: Long): Piece? = pieces.floorEntry(position)?.value?.takeIf { position < it.end }

    /** [position] 起第一个还没下载的位置。 */
    private fun missingFrom(position: Long): Long {
        var missing = if (position in runStart..runEnd) runEnd else position
        if (missing == position) runStart = position
        while (true) missing = pieceAt(missing)?.end ?: break
        runEnd = missing
        return missing
    }

    /** 从播放位置到 [until] 占着几块。 */
    private fun slotsAhead(until: Long): Int = pieces.values.count { it.end > position && it.start < until }

    private fun hasRoomAhead(until: Long, count: Int): Boolean =
        slotsAhead(until) + count <= maxSlots - maxSlots / KEPT_SHARE

    /** 给从 [start] 开始的一块找个地方。往后的已经够多了时返回 null。 */
    private fun takeSlot(start: Long): Int? {
        if (!hasRoomAhead(start, 1)) return null
        freeSlots.removeFirstOrNull()?.let { return it }
        if (usedSlots < maxSlots) {
            if (storage.hasRoom()) return usedSlots++
            maxSlots = usedSlots
        }
        if (maxSlots < MIN_SLOTS) throw StorageException(IOException("存储空间不够"))
        val farthest = replaceable(start).maxByOrNull {
            if (it.end <= position) position - it.end else it.start - position
        } ?: return null
        pieces.remove(farthest.start)
        // 丢的可能正是数过的那一段里的
        runEnd = runStart
        return farthest.slot
    }

    /** 下载 [start] 开始的一块时可以丢掉的：播过的，或者更靠后的。 */
    private fun replaceable(start: Long): List<Piece> =
        pieces.values.filter { it.readers == 0 && !it.writing && (it.end <= position || it.start > start) }

    private fun hasSlot(start: Long): Boolean =
        freeSlots.isNotEmpty() || usedSlots < maxSlots || replaceable(start).isNotEmpty()

    /** 存着视频从 [start] 起的一段。 */
    private class Piece(val start: Long, val slot: Int) {
        var filled = 0
        var writing = true
        var readers = 0
        val end: Long get() = start + filled
    }

    /** 从 [position] 往后下载，直到下完、碰到已经有的，或者作废。 */
    private inner class Downloader(var position: Long) : Runnable {
        var cancelled = false
        private val buffer = ByteArray(READ_BYTES)
        private var piece: Piece? = null

        override fun run() {
            try {
                var errors = 0
                while (true) {
                    if (!awaitRoom()) return
                    val failure = try {
                        connect(position).use(::download)
                        return
                    } catch (e: StorageException) {
                        lock.withLock { if (!cancelled) giveUp() }
                        return
                    } catch (_: OutOfRoom) {
                        // 存满了：断开连接，不占着服务器，等播放器读掉一些再连
                        errors = 0
                        continue
                    } catch (e: IOException) {
                        e
                    } catch (e: RuntimeException) {
                        // 系统的网络库偶尔抛别的异常，不能让应用崩溃
                        IOException(e)
                    } catch (e: OutOfMemoryError) {
                        // 几个连接一起读时，每个要好几 MB。这里不是播放器的加载线程，没有人替它接住
                        IOException(e)
                    }
                    if (!awaitRetry(failure, errors++)) return
                }
            } finally {
                lock.withLock {
                    finishPiece()
                    writers--
                    if (downloader === this) {
                        downloader = null
                        // 碰到已经有的那一段了，接着下载它后面的
                        try {
                            if (error == null) keepDownloading()
                        } catch (_: OutOfMemoryError) {
                            // 这里没有人替它接住。播放器读到那里时再开，还是开不了就由播放器报错
                        }
                    }
                    changed.signalAll()
                    closeStorageWhenIdle()
                }
            }
        }

        private fun download(source: VideoDownload) {
            val total = source.open()
            lock.withLock {
                if (cancelled) return
                if (total == null) return giveUp()
                length = total
                changed.signalAll()
            }
            while (true) {
                val (target, room) = lock.withLock {
                    if (cancelled || position == length) return
                    val unfinished = piece?.takeIf { it.filled < storage.slotBytes }
                    // 正好接上已经有的一块：跳回以前跳过的章节时，每一块都从同样的位置开始
                    if (unfinished == null && pieceAt(position) != null) return
                    val target = unfinished ?: newPiece() ?: throw OutOfRoom()
                    // 后面已经有了的不再下载
                    val next = pieces.higherKey(target.start) ?: Long.MAX_VALUE
                    if (position == next) return
                    target to
                        minOf((storage.slotBytes - target.filled).toLong(), next - position, buffer.size.toLong())
                            .toInt()
                }
                val read = source.read(buffer, 0, room)
                if (read == C.RESULT_END_OF_INPUT) throw IOException("下载提前结束")
                try {
                    storage.write(target.slot, target.filled, buffer, read)
                } catch (e: IOException) {
                    throw StorageException(e)
                }
                lock.withLock {
                    // 作废以后别的线程可能已经从这里接着下载了，写进去的不算
                    if (cancelled) return
                    target.filled += read
                    position += read
                    changed.signalAll()
                }
            }
        }

        private fun newPiece(): Piece? {
            finishPiece()
            val slot = takeSlot(position) ?: return null
            return Piece(position, slot).also {
                piece = it
                pieces[position] = it
            }
        }

        private fun finishPiece() {
            val finished = piece ?: return
            piece = null
            finished.writing = false
            if (finished.filled > 0) return
            pieces.remove(finished.start, finished)
            freeSlots += finished.slot
        }

        /** 存满时等播放器读掉一些；作废了返回 false。攒够几块再连，免得每读掉一块就连一次。 */
        private fun awaitRoom(): Boolean = lock.withLock {
            while (!cancelled && !(
                    hasRoomAhead(position, minOf(RESUME_SLOTS, maxSlots / KEPT_SHARE)) && hasSlot(position)
                    )
            ) {
                awaitQuietly(null)
            }
            !cancelled
        }

        /**
         * 播放器正等着这里时把错误交给它，由它决定要不要再试。还有得播时过一会儿自己再试，途中播放器读到这里了就马上试：
         * 可能早就能连上了。作废了、交给播放器了返回 false。
         */
        private fun awaitRetry(failure: IOException, errors: Int): Boolean = lock.withLock {
            finishPiece()
            if (!cancelled && isPlayerWaiting()) {
                error = failure
                return false
            }
            var left = TimeUnit.MILLISECONDS.toNanos(retryDelay(errors))
            while (!cancelled && left > 0 && !isPlayerWaiting()) left = awaitQuietly(left)
            !cancelled
        }

        private fun isPlayerWaiting(): Boolean = waiting && this@DiskBuffer.position == position

        private fun awaitQuietly(nanos: Long?): Long = try {
            if (nanos == null) changed.await().let { 0 } else changed.awaitNanos(nanos)
        } catch (_: InterruptedException) {
            cancelled = true
            0
        }
    }

    private class OutOfRoom : IOException()

    private class StorageException(cause: IOException) : IOException(cause)

    private companion object {
        const val READ_BYTES = 64 * 1024

        /** 播过的留几分之一。 */
        const val KEPT_SHARE = 4

        /** 存满以后，空出这么多块再接着下载。 */
        const val RESUME_SLOTS = 8
        const val MIN_SLOTS = 8
    }
}

/**
 * 存放下载到的视频的临时文件，分成 [slots] 个格子，每个 [slotBytes]。
 *
 * 打开后马上从文件夹里删掉：关掉以后系统就收回空间，应用被强行结束时也不会留下几 GB 的文件。
 * 不用 FileChannel：加载线程随时会被中断，中断时它会把整个文件关掉。
 */
internal class BufferStorage(
    directory: File,
    val slots: Int,
    val slotBytes: Int = SLOT_BYTES,
    /** 存储空间还能用多少字节。 */
    private val availableBytes: () -> Long,
) : Closeable {
    private val writer: RandomAccessFile
    private val reader: RandomAccessFile

    init {
        directory.mkdirs()
        val file = File.createTempFile("video", null, directory)
        try {
            writer = RandomAccessFile(file, "rw")
            reader = RandomAccessFile(file, "r")
        } finally {
            file.delete()
        }
    }

    /** 播放途中别的应用也在用存储空间，剩得太少时不再占更多。 */
    fun hasRoom(): Boolean = availableBytes() >= RESERVED_BYTES + slotBytes

    fun write(slot: Int, at: Int, bytes: ByteArray, count: Int): Unit = synchronized(writer) {
        writer.seek(slot.toLong() * slotBytes + at)
        writer.write(bytes, 0, count)
    }

    fun read(slot: Int, at: Int, bytes: ByteArray, offset: Int, count: Int): Unit = synchronized(reader) {
        reader.seek(slot.toLong() * slotBytes + at)
        reader.readFully(bytes, offset, count)
    }

    override fun close() {
        synchronized(writer) { writer.close() }
        synchronized(reader) { reader.close() }
    }

    companion object {
        private const val MIB = 1024L * 1024
        const val SLOT_BYTES = 4 * 1024 * 1024

        /** 给系统和别的应用留着，系统在剩几百 MB 时就会报存储空间不足。 */
        private const val RESERVED_BYTES = 1024 * MIB
        private const val MAX_BYTES = 4096 * MIB

        /** 比这还少就不值得了，和内存里的差不多。 */
        private const val MIN_BYTES = 256 * MIB

        /** 还有 [availableBytes] 可用时拿多少来缓冲：留出 1 GB 后的一半，最多 4 GB。太少时返回 0。 */
        fun capacity(availableBytes: Long): Long =
            minOf((availableBytes - RESERVED_BYTES) / 2, MAX_BYTES).takeIf { it >= MIN_BYTES } ?: 0
    }
}
