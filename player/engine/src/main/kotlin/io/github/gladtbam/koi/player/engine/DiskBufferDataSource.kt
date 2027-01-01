package io.github.gladtbam.koi.player.engine

import android.content.Context
import android.net.Uri
import android.os.StatFs
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** 设置里“缓冲到存储空间”在这台设备上最多占多少字节；可用空间太少、用不了时是 0。要读存储空间的信息，不在主线程上调用。 */
fun storageBufferBytes(context: Context): Long =
    bufferCapacity(StorageBuffering.internalDirectory(context), removable = false)

/** [directory] 里最多能拿多少来缓冲。先清掉 Koi 自己以前留下的，见 [TemporaryFiles.makeRoom]。 */
@Throws(InterruptedIOException::class)
internal fun bufferCapacity(directory: File, removable: Boolean): Long {
    TemporaryFiles.makeRoom(directory)
    return BufferStorage.capacity(availableBytes(directory), removable)
}

/** 播放途中清除了应用的缓存时，[directory] 已经没有了，问它上一级的：都在同一个存储空间里。 */
internal fun availableBytes(directory: File): Long = try {
    generateSequence(directory, File::getParentFile).firstOrNull(File::exists)?.let { StatFs(it.path).availableBytes }
        ?: 0
} catch (_: IllegalArgumentException) {
    // 正好拔掉了
    0
}

/**
 * 一次播放的 [DiskBuffer]。只存第一个打开的地址，也就是视频文件；知道地址之后才占用存储空间。
 *
 * 放在 [volumeId] 这个 U 盘或存储卡上，为 null 时放在自带的存储空间里。没插着时只用内存缓冲，不改用自带的：
 * 选 U 盘往往就是不想写自带的。播放中拔掉时马上关掉文件，播放器接着从服务器读，见 [DiskBuffer.abandon] 和 [EjectSignal]。
 */
@OptIn(UnstableApi::class)
internal class StorageBuffering(
    private val context: Context,
    private val volumeId: String?,
    /** 片子平均每秒有多少字节，见 [StoragePace]。 */
    private val neededBytesPerSecond: Long?,
) : Closeable {
    private var uri: Uri? = null
    private var buffer: DiskBuffer? = null

    /** 用着 U 盘时，等它被拔掉。 */
    private var watch: EjectWatch? = null

    /** 正在清旧文件、量空间、建文件。慢的盘要好几秒，所以不拿着锁：主线程会来问缓冲了多少、结束播放。 */
    private var preparing = false
    private var closed = false
    private var ejected = false

    /** 存着 [spec] 这个地址的缓冲；用不了时返回 null。 */
    @Throws(InterruptedIOException::class)
    fun bufferFor(spec: DataSpec, network: DataSource.Factory): DiskBuffer? {
        synchronized(this) {
            if (closed || ejected) return null
            if (uri != null) return buffer.takeIf { spec.uri == uri }
            uri = spec.uri
            preparing = true
        }
        var prepared: DiskBuffer? = null
        try {
            prepared = prepare(spec, network)
        } catch (e: InterruptedIOException) {
            // 刚开始放就跳走了，下次打开时再准备
            synchronized(this) { uri = null }
            throw e
        } finally {
            val useless = synchronized(this) {
                buffer = prepared
                preparing = false
                closed || ejected || prepared == null
            }
            if (useless) leave()
        }
        return synchronized(this) { buffer }
    }

    private fun prepare(spec: DataSpec, network: DataSource.Factory): DiskBuffer? {
        if (volumeId == null) return create(internalDirectory(context), spec, network)
        val directory = BufferVolumes.directory(context, volumeId) ?: return null
        val started = EjectWatch.start(context, directory, onEject = {
            synchronized(this) { ejected = true }
            leave()
        }) ?: return null
        synchronized(this) { watch = started }
        return create(directory, spec, network)
    }

    private fun create(directory: File, spec: DataSpec, network: DataSource.Factory): DiskBuffer? {
        val removable = volumeId != null
        val slots = (bufferCapacity(directory, removable) / BufferStorage.SLOT_BYTES).toInt()
        if (slots == 0) return null
        return try {
            DiskBuffer(
                BufferStorage(directory, slots, removable = removable) { availableBytes(directory) },
                { position -> SourceDownload(network, spec, position) },
                THREADS,
                neededBytesPerSecond = neededBytesPerSecond,
            )
        } catch (_: IOException) {
            null
        }
    }

    /** 播放结束了、U 盘拔掉了，或者用不了。U 盘上的文件在后台关好以后，才能不挡系统的信号。 */
    private fun leave() {
        val (watching, leaving, ended) = synchronized(this) {
            // 准备好以后由准备的线程来
            if (preparing) return
            Triple(watch, buffer, closed).also {
                watch = null
                buffer = null
            }
        }
        if (ended) leaving?.close()
        if (watching == null) return
        watching.stop()
        THREADS.execute {
            leaving?.abandon()
            watching.filesClosed()
        }
    }

    /** 播放器读到的地方往后，存储空间里还连着多长。片子一共 [durationMillis]，按平均码率估算。 */
    @Synchronized
    fun millisAhead(durationMillis: Long): Long = buffer?.let { (it.shareAhead * durationMillis).toLong() } ?: 0

    /** 还在往存储空间里下载；存满了、下完了都不算。 */
    @Synchronized
    fun isFilling(): Boolean = buffer?.isFilling == true

    /** 播放器后面的都下载完了；没有用上存储空间时为 null。 */
    @Synchronized
    fun isComplete(): Boolean? = buffer?.isComplete

    override fun close() {
        synchronized(this) { closed = true }
        leave()
    }

    private class SourceDownload(
        network: DataSource.Factory,
        private val spec: DataSpec,
        private val position: Long,
        private val source: DataSource = network.createDataSource(),
    ) : VideoDownload,
        DataReader by source {
        override fun open(): Long? {
            val length = source.open(spec.buildUpon().setPosition(position).setLength(C.LENGTH_UNSET.toLong()).build())
            val headers = source.responseHeaders
            val seekable = headers.any { (name, values) ->
                name.equals("Content-Range", ignoreCase = true) ||
                    (
                        name.equals("Accept-Ranges", ignoreCase = true) &&
                            values.any { it.equals("bytes", ignoreCase = true) }
                        )
            }
            return if (seekable && length != C.LENGTH_UNSET.toLong()) position + length else null
        }

        override fun close() = source.close()
    }

    companion object {
        /** 下载用的线程，闲一会儿就没了。 */
        private val THREADS: Executor = Executors.newCachedThreadPool { task ->
            Thread(task, "Koi:storage-buffer").apply { isDaemon = true }
        }

        fun internalDirectory(context: Context): File = File(context.cacheDir, "video").apply { mkdirs() }
    }
}

/** 从 [StorageBuffering] 里读视频；存不了时照常直接从 [network] 读。 */
@OptIn(UnstableApi::class)
internal class DiskBufferDataSource(private val network: DataSource.Factory, private val buffering: StorageBuffering) :
    DataSource {
    private val listeners = mutableListOf<TransferListener>()
    private var spec: DataSpec? = null
    private var buffer: DiskBuffer? = null

    /** 直接从服务器读时用它。 */
    private var direct: DataSource? = null

    /** 已经读了多少，还剩多少。 */
    private var done = 0L
    private var remaining = 0L

    /** 先整段读到这里：有的片子（TrueHD 音轨）一秒要读几千次，每次只要几十个字节。 */
    private val chunk by lazy(LazyThreadSafetyMode.NONE) { ByteArray(CHUNK_BYTES) }
    private var chunkFrom = 0
    private var chunkEnd = 0

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        done = 0
        chunkFrom = 0
        chunkEnd = 0
        val stored = buffering.bufferFor(dataSpec, network)
        val total = stored?.open(dataSpec.position) ?: return openDirect(dataSpec)
        buffer = stored
        val rest = (total - dataSpec.position).coerceAtLeast(0)
        remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) rest else minOf(dataSpec.length, rest)
        return remaining
    }

    private fun openDirect(dataSpec: DataSpec): Long {
        buffer = null
        val source = network.createDataSource()
        listeners.forEach(source::addTransferListener)
        direct = source
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val stored = this.buffer ?: return checkNotNull(direct).read(buffer, offset, length)
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        if (chunkFrom == chunkEnd) {
            val read = stored.read(chunk, 0, minOf(CHUNK_BYTES.toLong(), remaining).toInt())
            if (read == null) {
                // 存储空间出了问题，从读到的地方改为直接读
                openDirect(checkNotNull(spec).subrange(done))
                return checkNotNull(direct).read(buffer, offset, length)
            }
            if (read == C.RESULT_END_OF_INPUT) return read
            chunkFrom = 0
            chunkEnd = read
        }
        val read = minOf(length, chunkEnd - chunkFrom)
        chunk.copyInto(buffer, offset, chunkFrom, chunkFrom + read)
        chunkFrom += read
        done += read
        remaining -= read
        return read
    }

    override fun getUri(): Uri? = direct?.uri ?: spec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = direct?.responseHeaders ?: emptyMap()

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
    }

    override fun close() {
        spec = null
        buffer = null
        val source = direct
        direct = null
        source?.close()
    }

    class Factory(private val network: DataSource.Factory, private val buffering: StorageBuffering) :
        DataSource.Factory {
        override fun createDataSource(): DataSource = DiskBufferDataSource(network, buffering)
    }

    private companion object {
        const val CHUNK_BYTES = 64 * 1024
    }
}
