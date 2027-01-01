package io.github.gladtbam.koi.player.engine

import android.util.Log
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.datasource.DataSpec
import io.github.gladtbam.koi.core.model.FontAttachment
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min

/**
 * 服务器转码时，片子里的字体不在流里，要单独交给 libass。
 *
 * 字体要在 libass 建第一条 ASS 字幕轨之前交进去：libass 选过一次字体后就记住结果，之后再来的字体用不上。
 * 所以字幕开始读之前先调用 [awaitLoaded] 等它们。
 *
 * 换播放器之前的那个播放器交过的字体（[carried]）按文件名对上的直接用，其余的从服务器下载，几个一起下。
 * 服务器第一次取附件要先读一遍整个文件，可能要十几秒到一两分钟；等太久就不等了，字幕先用替代字体显示，
 * 之后下载完的字体马上交给 libass，还没选过字体的样式能用上。
 *
 * 下载中的字体放在 Java 内存里，和播放缓冲共用系统给应用的那一点：几个加起来不超过 [heapBytes]，
 * 放不下的排队，自己就比它大的跳过。交给 libass 以后不再占。
 */
internal class SubtitleFontLoader(
    private val fonts: List<FontAttachment>,
    private val carried: List<LoadedFont>,
    private val playbackFonts: PlaybackFonts,
    private val heapBytes: Int,
    private val download: FontDownload,
) {
    /** 下载一个字体，在下载线程上调用；失败或者太大时抛出 [IOException]。 */
    fun interface FontDownload {
        /** 知道有多大以后、分配内存之前调用 [reserve]，不知道时给 null。 */
        fun download(url: String, reserve: (bytes: Int?) -> Unit): ByteArray

        /** 断开正在下载的，在别的线程上调用。 */
        fun cancel() = Unit
    }

    private val loaded = CountDownLatch(1)

    /** 等到什么时候为止（[System.nanoTime]），第一条字幕来等时定下来。 */
    private val waitUntil = AtomicReference<Long?>()
    private val threads = CopyOnWriteArrayList<Thread>()

    @Volatile
    private var cancelled = false

    /** 还能放多少 KB 下载中的字体。先等的先给，大的不会一直轮不到。 */
    private val room = Semaphore(heapBytes / KIB, true)

    fun start() {
        val carriedByName = carried.associateBy { it.fileName }
        val have = mutableListOf<LoadedFont>()
        val missing = ConcurrentLinkedQueue<IndexedValue<FontAttachment>>()
        fonts.forEachIndexed { index, font ->
            carriedByName[font.fileName]?.let(have::add) ?: missing.add(IndexedValue(index, font))
        }
        have.forEach(playbackFonts::keep)
        if (have.isNotEmpty()) {
            Log.i(
                TAG,
                "${have.size} 个字体用上一个播放器的，下载 ${missing.size} 个",
            )
        }
        // 要算校验值、再复制给 libass，字体多时弱盒子上要零点几秒：不在主线程上做
        val handOver = { for (font in have) if (!cancelled) playbackFonts.add(font.fileName, font.bytes) }
        val download = {
            while (!cancelled) {
                val (index, font) = missing.poll() ?: break
                load(font, index)
            }
        }
        val jobs = listOfNotNull(handOver.takeIf { have.isNotEmpty() }) +
            List(min(MAX_PARALLEL_DOWNLOADS, missing.size)) { download }
        if (jobs.isEmpty()) loaded.countDown()
        val running = AtomicInteger(jobs.size)
        jobs.forEachIndexed { index, job ->
            threads += Thread({
                try {
                    job()
                } finally {
                    if (running.decrementAndGet() == 0) loaded.countDown()
                }
            }, "$THREAD_NAME-$index")
        }
        threads.forEach(Thread::start)
    }

    /** 在读字幕的线程上调用。 */
    fun awaitLoaded() {
        if (!awaitLoaded(TIMEOUT_MS)) Log.w(TAG, "字体 ${TIMEOUT_MS / 1000}s 内没下载完，先不等了")
    }

    /**
     * 等字体都交给 libass（下载失败的跳过），都交了返回 true。
     *
     * 从第一条字幕来等时算起，总共最多等 [timeoutMillis]：每条外挂字幕都会来等，等的时候快进、关了字幕又打开，
     * 还会中断了重新来，都接着等到那时为止。过了就不再等，再等只会让换的那条字幕晚出来。
     */
    internal fun awaitLoaded(timeoutMillis: Long): Boolean {
        val now = System.nanoTime()
        waitUntil.compareAndSet(null, now + TimeUnit.MILLISECONDS.toNanos(timeoutMillis))
        val left = (waitUntil.get() ?: now) - now
        return loaded.await(left.coerceAtLeast(0), TimeUnit.NANOSECONDS)
    }

    /** 马上停下：换播放器时新的那个也要下载，内存放不下两边的。 */
    fun cancel() {
        cancelled = true
        threads.forEach(Thread::interrupt)
        // 正在等服务器回应的收不到中断，要断开连接；断开时可能还要发数据，不能在主线程上
        if (loaded.count > 0) Thread(download::cancel, "$THREAD_NAME-cancel").start()
    }

    private fun load(font: FontAttachment, index: Int) {
        var reserved = 0
        try {
            val bytes = download.download(font.url) { size ->
                if (size != null && size > heapBytes) throw IOException("$size 字节，太大")
                val wanted = size?.let { (it + KIB - 1) / KIB } ?: (heapBytes / KIB)
                room.acquire(wanted)
                reserved = wanted
            }
            if (!cancelled) playbackFonts.add(font.fileName ?: "font-$index", bytes)
        } catch (e: IOException) {
            Log.w(TAG, "字体 ${font.fileName} 下载失败", e)
        } catch (_: InterruptedException) {
            // 见 cancel
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "内存放不下字体 ${font.fileName}，跳过", e)
        } finally {
            room.release(reserved)
        }
    }

    companion object {
        private const val TAG = "SubtitleFontLoader"
        private const val THREAD_NAME = "Koi:SubtitleFonts"
        private const val TIMEOUT_MS = 60_000L
        private const val KIB = 1024
        private const val MIB = 1024 * 1024

        /** 服务器取附件时要读文件，同时下太多反而拖慢它；三个一起已经比一个一个下快很多。 */
        const val MAX_PARALLEL_DOWNLOADS = 3

        /** 完整的中日韩字体也就二三十 MB，再大多半不是字体。 */
        internal const val MAX_FONT_BYTES = 64 * MIB

        /**
         * 系统给每个应用的 Java 内存上限是 [memoryClass]（MB）时，下载中的字体最多用多少。
         * 尽量放得下一个完整的中日韩字体；一百多 MB 的设备上播放缓冲用得多，不跟着涨。
         */
        fun heapBytes(memoryClass: Int): Int {
            val megabytes = maxOf(12, minOf(memoryClass / 4, 32), memoryClass / 6)
            return (megabytes * MIB).coerceAtMost(MAX_FONT_BYTES)
        }

        /**
         * 读到结尾；超过 [limit] 字节时抛出 [IOException]，不接着往内存里放。
         * [length] 是服务器说的大小，知道时一次分配好，不用边读边换更大的；不一定给，这时是 null。
         */
        internal fun readAtMost(input: DataReader, limit: Int, length: Int? = null): ByteArray {
            if (length != null) return readExactly(input, length)
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(64 * KIB)
            while (true) {
                val read = input.read(buffer, 0, buffer.size)
                if (read == C.RESULT_END_OF_INPUT) return output.toByteArray()
                output.write(buffer, 0, read)
                if (output.size() > limit) throw IOException("超过 $limit 字节，太大")
            }
        }

        private fun readExactly(input: DataReader, length: Int): ByteArray {
            val bytes = ByteArray(length)
            var count = 0
            while (count < length) {
                val read = input.read(bytes, count, length - count)
                if (read == C.RESULT_END_OF_INPUT) throw IOException("只有 $count 字节，应该有 $length")
                count += read
            }
            return bytes
        }
    }
}

/** 从服务器下载，请求时带上 [sources] 的请求头（登录令牌）；不收比 [limit] 字节大的。 */
internal class ServerFontDownload(private val sources: ServerHttpDataSource.Factory, private val limit: Int) :
    SubtitleFontLoader.FontDownload {
    private val active = ConcurrentHashMap.newKeySet<ServerHttpDataSource>()

    override fun download(url: String, reserve: (bytes: Int?) -> Unit): ByteArray {
        val source = sources.createDataSource(partialOnly = false)
        active += source
        try {
            val length = source.open(DataSpec(url.toUri()))
            if (length > limit) throw IOException("$length 字节，太大")
            val known = length.takeIf { it != C.LENGTH_UNSET.toLong() }?.toInt()
            reserve(known)
            return SubtitleFontLoader.readAtMost(source, limit, known)
        } finally {
            active -= source
            try {
                source.close()
            } catch (_: IOException) {
            }
        }
    }

    override fun cancel() = active.forEach(ServerHttpDataSource::cancel)
}
