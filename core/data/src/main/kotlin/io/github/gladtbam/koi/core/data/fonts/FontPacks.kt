package io.github.gladtbam.koi.core.data.fonts

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.fonts.FontDirs
import io.github.gladtbam.koi.core.fonts.FontPack
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 一个字体包现在的状态。 */
sealed interface FontPackState {
    data object Missing : FontPackState

    data class Downloading(val bytes: Long, val total: Long) : FontPackState

    data object Installed : FontPackState

    data class Failed(val error: FontPackError) : FontPackState
}

enum class FontPackError {
    /** 连不上或者下到一半断了。 */
    NETWORK,

    /** 下载下来的和固定的版本对不上。 */
    CHECKSUM,

    /** 存储空间不够。 */
    NO_SPACE,

    /** 写不进字体文件夹。 */
    STORAGE,
}

/** 一个字体包要下载的文件：放在哪、从哪下、多大、SHA-256。 */
internal data class PackFile(val fileName: String, val url: String, val sizeBytes: Long, val sha256: String) {
    companion object {
        fun of(pack: FontPack) = PackFile(pack.fileName, pack.url, pack.sizeBytes, pack.sha256)
    }
}

/**
 * 字体包（[FontPack]）的下载和删除。在设置里手动下载，不会自动下。
 *
 * 下载在应用的作用域里进行，离开设置页也会接着下完。先写到临时文件，大小和 SHA-256 都对上了再改名放进
 * [FontDirs.packs]：libass 在下一次开始播放时才扫描字体文件夹，不会读到写了一半的文件。
 */
@Singleton
class FontPacks internal constructor(
    private val dir: File,
    private val scope: CoroutineScope,
    private val io: CoroutineContext,
    private val open: (url: String) -> InputStream,
    private val allocatableBytes: (File) -> Long,
    private val log: (String, Throwable?) -> Unit,
    private val file: (FontPack) -> PackFile = PackFile::of,
) {

    @Inject
    constructor(@ApplicationContext context: Context, @ApplicationScope scope: CoroutineScope) : this(
        FontDirs.packs(context),
        scope,
        Dispatchers.IO,
        ::httpOpen,
        ImportedFonts.allocatableBytes(context),
        { message, error -> Log.w(TAG, message, error) },
    )

    private val _states = MutableStateFlow(FontPack.entries.associateWith(::stateOnDisk))
    val states: StateFlow<Map<FontPack, FontPackState>> = _states.asStateFlow()

    private val jobs = HashMap<FontPack, Job>()

    /** 开始下载；已经在下载时什么都不做。 */
    fun download(pack: FontPack) = synchronized(jobs) {
        if (jobs[pack]?.isActive == true) return
        set(pack, FontPackState.Downloading(0, file(pack).sizeBytes))
        val job = scope.launch(io) {
            val result = try {
                fetch(pack)
            } catch (e: IOException) {
                log("下载字体包 ${file(pack).fileName} 失败", e)
                FontPackState.Failed(FontPackError.NETWORK)
            }
            set(pack, result)
        }
        // 取消时（包括还没开始就取消）回到磁盘上的状态
        job.invokeOnCompletion { cause -> if (cause is CancellationException) set(pack, stateOnDisk(pack)) }
        jobs[pack] = job
    }

    /** 取消下载，已经下了的部分不留。 */
    fun cancel(pack: FontPack) {
        synchronized(jobs) { jobs.remove(pack) }?.cancel()
    }

    /** 删掉字体包，下一次开始播放时起不再用。 */
    fun delete(pack: FontPack) {
        cancel(pack)
        File(dir, file(pack).fileName).delete()
        set(pack, FontPackState.Missing)
    }

    private suspend fun fetch(pack: FontPack): FontPackState {
        val spec = file(pack)
        val staging = FontDirs.staging(dir).apply { mkdirs() }
        if (allocatableBytes(staging) < spec.sizeBytes + RESERVE_BYTES) return FontPackState.Failed(FontPackError.NO_SPACE)
        val temp = File(staging, "pack-${spec.fileName}.part")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0L
            var reported = 0L
            open(spec.url).use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        received += read
                        if (received > spec.sizeBytes) return FontPackState.Failed(FontPackError.CHECKSUM)
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        if (received - reported >= PROGRESS_STEP_BYTES) {
                            reported = received
                            set(pack, FontPackState.Downloading(received, spec.sizeBytes))
                        }
                    }
                }
            }
            if (received != spec.sizeBytes || digest.digest().toHex() != spec.sha256) {
                log("字体包 ${spec.fileName} 和固定的版本对不上：收到 $received 字节", null)
                return FontPackState.Failed(FontPackError.CHECKSUM)
            }
            dir.mkdirs()
            return if (temp.renameTo(File(dir, spec.fileName))) {
                FontPackState.Installed
            } else {
                FontPackState.Failed(FontPackError.STORAGE)
            }
        } finally {
            temp.delete()
        }
    }

    /** 文件在、大小对就算装好了：下载时核对过 SHA-256，这里不再把整个文件读一遍。 */
    private fun stateOnDisk(pack: FontPack): FontPackState {
        val spec = file(pack)
        return if (File(dir, spec.fileName).length() == spec.sizeBytes) FontPackState.Installed else FontPackState.Missing
    }

    private fun set(pack: FontPack, state: FontPackState) = _states.update { it + (pack to state) }

    companion object {
        private const val TAG = "FontPacks"
        private const val BUFFER_BYTES = 64 * 1024
        private const val PROGRESS_STEP_BYTES = 256 * 1024L

        /** 下载后至少还要留这么多空间，不把存储占满。 */
        const val RESERVE_BYTES = 50L * 1024 * 1024

        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000

        private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

        private fun httpOpen(url: String): InputStream {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                connection.disconnect()
                throw IOException("HTTP $code")
            }
            return object : FilterInputStream(connection.inputStream) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        connection.disconnect()
                    }
                }
            }
        }
    }
}
