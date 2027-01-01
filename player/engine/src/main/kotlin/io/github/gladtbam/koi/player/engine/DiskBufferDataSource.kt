package io.github.gladtbam.koi.player.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** 设置里“缓冲到存储空间”在这台设备上最多占多少字节；可用空间太少、用不了时是 0。要读存储空间的信息，不在主线程上调用。 */
fun storageBufferBytes(context: Context): Long =
    BufferStorage.capacity(availableBytes(StorageBuffering.internalDirectory(context)))

/** 播放途中清除了应用的缓存时，[directory] 已经没有了，问它上一级的：都在同一个存储空间里。 */
internal fun availableBytes(directory: File): Long =
    generateSequence(directory, File::getParentFile).firstOrNull(File::exists)?.let { StatFs(it.path).availableBytes }
        ?: 0

/**
 * 一次播放的 [DiskBuffer]。只存第一个打开的地址，也就是视频文件；知道地址之后才占用存储空间。
 *
 * 放在 [volumeId] 这个 U 盘或存储卡上，为 null 时放在自带的存储空间里。没插着时只用内存缓冲，不改用自带的：
 * 选 U 盘往往就是不想写自带的。播放中拔掉时马上关掉文件，播放器接着从服务器读，见 [DiskBuffer.abandon] 和 [EjectSignal]。
 */
@OptIn(UnstableApi::class)
internal class StorageBuffering(private val context: Context, private val volumeId: String?) : Closeable {
    private var uri: Uri? = null
    private var buffer: DiskBuffer? = null
    private var closed = false

    /** 用着 U 盘时，等它被拔掉。 */
    private var ejectReceiver: BroadcastReceiver? = null

    /** 存着 [spec] 这个地址的缓冲；用不了时返回 null。 */
    @Synchronized
    fun bufferFor(spec: DataSpec, network: DataSource.Factory): DiskBuffer? {
        if (closed) return null
        if (uri == null) {
            uri = spec.uri
            buffer =
                if (volumeId == null) create(internalDirectory(context), spec, network) else onVolume(spec, network)
        }
        return buffer.takeIf { spec.uri == uri }
    }

    private fun create(directory: File, spec: DataSpec, network: DataSource.Factory): DiskBuffer? {
        val removable = volumeId != null
        val slots = (BufferStorage.capacity(availableBytes(directory), removable) / BufferStorage.SLOT_BYTES).toInt()
        if (slots == 0) return null
        return try {
            DiskBuffer(
                BufferStorage(directory, slots, removable = removable) { availableBytes(directory) },
                { position -> SourceDownload(network, spec, position) },
                THREADS,
            )
        } catch (_: IOException) {
            null
        }
    }

    private fun onVolume(spec: DataSpec, network: DataSource.Factory): DiskBuffer? {
        val directory = BufferVolumes.directory(context, checkNotNull(volumeId)) ?: return null
        if (!EjectSignal.hold()) return null
        // 先等着再打开文件：正好在中间拔掉时也要知道
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.data?.path?.let(directory::startsWith) == true) leaveVolume()
            }
        }
        context.listen(receiver, Intent.ACTION_MEDIA_EJECT, Intent.ACTION_MEDIA_BAD_REMOVAL)
        ejectReceiver = receiver
        return create(directory, spec, network).also { if (it == null) leaveVolume() }
    }

    /** 不再用 U 盘：拔掉了，或者播放结束了。文件在后台关，慢的盘要等一阵，关好以后才能不挡系统的信号。 */
    private fun leaveVolume() {
        val (receiver, leaving) = synchronized(this) {
            val receiver = ejectReceiver ?: return
            ejectReceiver = null
            (receiver to buffer).also { buffer = null }
        }
        context.unregisterReceiver(receiver)
        THREADS.execute {
            leaving?.abandon()
            EjectSignal.release()
        }
    }

    /** 播放器读到的地方往后，存储空间里还连着多长。片子一共 [durationMillis]，按平均码率估算。 */
    @Synchronized
    fun millisAhead(durationMillis: Long): Long = buffer?.let { (it.shareAhead * durationMillis).toLong() } ?: 0

    override fun close() {
        synchronized(this) {
            closed = true
            buffer?.close()
            if (ejectReceiver == null) buffer = null
        }
        leaveVolume()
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
