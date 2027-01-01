package io.github.gladtbam.koi.player.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Environment
import android.os.storage.StorageManager
import androidx.core.content.ContextCompat
import io.github.gladtbam.koi.core.model.BufferVolume
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** 插着的一个 U 盘或存储卡，[bufferBytes] 是最多拿多少来缓冲，空间太少时为 0。 */
data class ConnectedVolume(val volume: BufferVolume, val bufferBytes: Long)

/**
 * 能放视频缓冲的 U 盘和存储卡。只用系统分给 Koi 的那个文件夹，不用申请权限；有些盒子不让应用用 U 盘，那里就一个都没有。
 * 都要读存储空间的信息，不在主线程上调用。
 */
object BufferVolumes {

    fun connected(context: Context): List<ConnectedVolume> = removable(context).map { (volume, directory) ->
        ConnectedVolume(volume, bufferCapacity(directory, removable = true))
    }

    /** 插着哪些，插上、拔掉时更新。 */
    fun changes(context: Context): Flow<List<ConnectedVolume>> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(Unit)
            }
        }
        context.listen(receiver, Intent.ACTION_MEDIA_MOUNTED, Intent.ACTION_MEDIA_UNMOUNTED)
        send(Unit)
        awaitClose { context.unregisterReceiver(receiver) }
    }.conflate().map { connected(context) }.flowOn(Dispatchers.IO)

    /** 放缓冲的文件夹；[id] 说的那个没插着时为 null。 */
    internal fun directory(context: Context, id: String): File? =
        removable(context).firstOrNull { (volume, _) -> volume.id == id }?.second

    /**
     * 往 [id] 这个盘上写一小段，量它每秒能写多少字节；写不进去、没插着时返回 null。最多写 [TEST_BYTES]，最长约 [TEST_MILLIS] 毫秒。
     * 写完要真的落到盘上才算，不然量到的是内存的速度。
     */
    fun measureWrite(context: Context, id: String): Long? {
        val directory = directory(context, id) ?: return null
        val test = WriteTest(directory)
        val watch = EjectWatch.start(context, directory, onEject = test::stop) ?: return null
        return try {
            test.run()
        } catch (_: IOException) {
            null
        } finally {
            watch.stop()
            watch.filesClosed()
        }
    }

    private class WriteTest(private val directory: File) {
        private var open: RandomAccessFile? = null
        private var stopped = false

        /** 盘拔掉了：马上关掉文件，正在写的会得到一个错误。在主线程上调用，关文件可能要等一阵，所以另开一个线程。 */
        @Synchronized
        fun stop() {
            stopped = true
            val file = open ?: return
            thread(name = "Koi:eject") { file.close() }
        }

        @Synchronized
        private fun use(file: RandomAccessFile) {
            if (stopped) throw IOException("盘拔掉了")
            open = file
        }

        fun run(): Long {
            // 随机数据：有的盘会压缩，全是 0 时快得不真实
            val chunk = Random.nextBytes(TEST_CHUNK_BYTES)
            val path = TemporaryFiles.create(directory)
            try {
                return RandomAccessFile(path, "rw").use { file ->
                    use(file)
                    val started = System.nanoTime()
                    var written = 0L
                    var elapsed = 0L
                    while (written < TEST_BYTES && elapsed < TEST_MILLIS * NANOS_PER_MILLI) {
                        file.write(chunk)
                        file.fd.sync()
                        written += chunk.size
                        elapsed = System.nanoTime() - started
                    }
                    written * NANOS_PER_MILLI * 1_000 / elapsed.coerceAtLeast(1)
                }
            } finally {
                TemporaryFiles.delete(path)
            }
        }
    }

    private fun removable(context: Context): List<Pair<BufferVolume, File>> {
        val storage = context.getSystemService(StorageManager::class.java)
        return context.externalCacheDirs.filterNotNull().mapNotNull { directory ->
            val usable = try {
                Environment.isExternalStorageRemovable(directory) &&
                    Environment.getExternalStorageState(directory) == Environment.MEDIA_MOUNTED
            } catch (_: IllegalArgumentException) {
                // 正好拔掉了
                false
            }
            val volume = storage.getStorageVolume(directory).takeIf { usable } ?: return@mapNotNull null
            val id = volume.uuid ?: return@mapNotNull null
            BufferVolume(id, volume.getDescription(context) ?: id) to File(directory, "video")
        }
    }

    private const val TEST_BYTES = 64L * 1024 * 1024
    private const val TEST_CHUNK_BYTES = 4 * 1024 * 1024
    private const val TEST_MILLIS = 8_000L
    private const val NANOS_PER_MILLI = 1_000_000L
}

/** 系统在插上、拔掉 U 盘时发的广播 [actions]，都带着挂载的位置。 */
internal fun Context.listen(receiver: BroadcastReceiver, vararg actions: String) {
    val filter = IntentFilter().apply {
        actions.forEach(::addAction)
        addDataScheme("file")
    }
    ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
}
