package io.github.gladtbam.koi.core.data.screenshots

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** 一张截图，[takenAtMillis] 是什么时候截的。 */
data class Screenshot(val file: File, val takenAtMillis: Long)

/** 在电视上看和删除截图。 */
interface ScreenshotAlbum {
    /** 新的在前面；放了太久的先删掉。 */
    suspend fun all(): List<Screenshot>

    suspend fun delete(screenshot: Screenshot)
}

/**
 * 播放时截的图。放在缓存目录里，在设置里看（[ScreenshotAlbum]），或者用手机从局域网网页取走（[ScreenshotServer]）；
 * 电视上没有相册，不往系统的图片目录里放。
 *
 * 只留最近的：超过 [MAX_COUNT] 张、[MAX_TOTAL_BYTES] 或者 [MAX_AGE_MILLIS] 的删掉。文件名只有时间，不写片名。
 */
@Singleton
class Screenshots internal constructor(
    private val dir: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val freeBytes: (File) -> Long = File::getUsableSpace,
) : ScreenshotAlbum {
    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.cacheDir, "screenshots"))

    private val _count = MutableStateFlow(0)

    /** 现在有几张。第一次调 [removeOld] 之前是 0。 */
    val count: StateFlow<Int> = _count.asStateFlow()

    /** 删掉放了太久的，顺便数一下还有几张。开始播放时调用。 */
    suspend fun removeOld(): Unit = withContext(Dispatchers.IO) { trim() }

    /** 存一张 JPEG，内容由 [write] 写进去。写不下、[write] 出错时返回 false，不留半张。 */
    suspend fun save(write: (OutputStream) -> Unit): Boolean = withContext(Dispatchers.IO) { store(write) }

    @Synchronized
    private fun store(write: (OutputStream) -> Unit): Boolean {
        val temp = File(dir, TEMP_NAME)
        return try {
            dir.mkdirs()
            if (freeBytes(dir) < MIN_FREE_BYTES) throw IOException("存储空间不够")
            temp.outputStream().buffered().use(write)
            val file = freeName()
            if (!temp.renameTo(file)) throw IOException("改不了名")
            file.setLastModified(now())
            true
        } catch (e: IOException) {
            Log.w(TAG, "截图没存下来", e)
            temp.delete()
            false
        } finally {
            trim()
        }
    }

    /** 新的在前面。 */
    @Synchronized
    internal fun list(): List<File> =
        files().sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })

    /** 叫 [name] 的那张；没有时为 null。只在列出来的里面找，网页上来的名字再怪也读不到别的文件。 */
    internal fun find(name: String): File? = list().firstOrNull { it.name == name }

    override suspend fun all(): List<Screenshot> = withContext(Dispatchers.IO) {
        trim()
        list().map { Screenshot(it, it.lastModified()) }
    }

    override suspend fun delete(screenshot: Screenshot): Unit = withContext(Dispatchers.IO) { remove(screenshot.file) }

    @Synchronized
    private fun remove(file: File) {
        file.delete()
        _count.value = files().size
    }

    /** 占多少字节，读文件，在后台线程上调用。 */
    fun sizeBytes(): Long = files().sumOf { it.length() }

    /** 全部删掉，在后台线程上调用。 */
    @Synchronized
    fun clear() {
        files().forEach { it.delete() }
        _count.value = files().size
    }

    @Synchronized
    private fun trim() {
        val oldest = now() - MAX_AGE_MILLIS
        var total = 0L
        list().forEachIndexed { index, file ->
            total += file.length()
            // 只有一张时再大也留着
            if ((index > 0 && (index >= MAX_COUNT || total > MAX_TOTAL_BYTES)) ||
                file.lastModified() < oldest
            ) {
                file.delete()
            }
        }
        _count.value = files().size
    }

    private fun files(): List<File> = dir.listFiles { file -> file.name.endsWith(EXTENSION) }.orEmpty().toList()

    /** 按时间起名，同一秒里截了两张时加序号。 */
    private fun freeName(): File {
        // 数字固定用 0–9：有的语言默认用别的写法
        val time = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date(now()))
        return generateSequence(1) { it + 1 }
            .map { File(dir, if (it == 1) "Koi-$time$EXTENSION" else "Koi-$time-$it$EXTENSION") }
            .first { !it.exists() }
    }

    internal companion object {
        private const val TAG = "KoiScreenshots"
        private const val TEMP_NAME = "saving.tmp"
        private const val EXTENSION = ".jpg"

        const val MAX_COUNT = 30
        const val MAX_TOTAL_BYTES = 50L * 1024 * 1024
        const val MAX_AGE_DAYS = 7
        const val MAX_AGE_MILLIS = MAX_AGE_DAYS * 24 * 3_600_000L

        /** 至少给系统留这么多空间。 */
        const val MIN_FREE_BYTES = 50L * 1024 * 1024
    }
}
