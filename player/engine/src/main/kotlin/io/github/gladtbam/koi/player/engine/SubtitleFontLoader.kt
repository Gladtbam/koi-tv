package io.github.gladtbam.koi.player.engine

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import io.github.gladtbam.koi.core.model.FontAttachment
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min

/**
 * 服务器转码时，片子里的字体不在流里，要单独交给 libass。
 *
 * 字体要在 libass 建第一条 ASS 字幕轨之前交进去：libass 选过一次字体后就记住结果，之后再来的字体用不上。
 * 所以字幕开始读之前先调用 [awaitLoaded] 等它们，到那时才一起交给 libass。不能早交：播放器设置播放内容时
 * libass-android 会清掉还没建字幕轨时收到的字体。
 *
 * 换播放器之前的那个播放器交过的字体（[carried]）按文件名对上的直接用，其余的从服务器下载，几个一起下。
 * 服务器第一次取附件要先读一遍整个文件，可能要十几秒到一两分钟；等太久就不等了，字幕先用替代字体显示，
 * 之后下载完的字体马上交给 libass，还没选过字体的样式能用上。
 */
internal class SubtitleFontLoader(
    private val fonts: List<FontAttachment>,
    private val carried: List<LoadedFont>,
    private val playbackFonts: PlaybackFonts,
    /** 下载一个字体，在下载线程上调用；失败或者太大时抛出 [IOException]。 */
    private val download: (url: String) -> ByteArray,
) {
    private val loaded = CountDownLatch(1)

    @Volatile
    private var cancelled = false

    /** 还没交给 libass 的字体；[delivering] 之后直接交。 */
    private val waiting = ArrayList<Pair<String, ByteArray>>()
    private var delivering = false

    fun start() {
        val carriedByName = carried.associateBy { it.fileName }
        val missing = ConcurrentLinkedQueue<IndexedValue<FontAttachment>>()
        fonts.forEachIndexed { index, font ->
            val have = font.fileName?.let(carriedByName::get)
            if (have != null) receive(have.fileName, have.bytes) else missing += IndexedValue(index, font)
        }
        if (carried.isNotEmpty() && fonts.isNotEmpty()) {
            Log.i(
                TAG,
                "${fonts.size - missing.size} 个字体用上一个播放器的，下载 ${missing.size} 个",
            )
        }
        val workers = min(MAX_PARALLEL_DOWNLOADS, missing.size)
        if (workers == 0) {
            loaded.countDown()
            return
        }
        val running = AtomicInteger(workers)
        repeat(workers) { worker ->
            Thread({
                try {
                    while (!cancelled) {
                        val (index, font) = missing.poll() ?: break
                        load(font, index)
                    }
                } finally {
                    if (running.decrementAndGet() == 0) loaded.countDown()
                }
            }, "$THREAD_NAME-$worker").start()
        }
    }

    /** 在读字幕的线程上调用。 */
    fun awaitLoaded() {
        if (!awaitLoaded(TIMEOUT_MS)) Log.w(TAG, "字体 ${TIMEOUT_MS / 1000}s 内没下载完，先不等了")
    }

    /**
     * 等字体都准备好（下载失败的跳过），最多等 [timeoutMillis]，然后把准备好的交给 libass；之后到的直接交。
     * 都准备好了返回 true。已经等过一次（每条外挂字幕都会来等）就不再等：之后到的字体本来就直接交给 libass，
     * 再等只会让换的那条字幕晚出来。
     */
    internal fun awaitLoaded(timeoutMillis: Long): Boolean {
        synchronized(waiting) {
            if (delivering) return loaded.count == 0L
        }
        val done = loaded.await(timeoutMillis, TimeUnit.MILLISECONDS)
        synchronized(waiting) {
            delivering = true
            for ((name, bytes) in waiting) playbackFonts.add(name, bytes)
            waiting.clear()
        }
        return done
    }

    private fun receive(fileName: String, bytes: ByteArray) {
        synchronized(waiting) {
            if (delivering) playbackFonts.add(fileName, bytes) else waiting += fileName to bytes
        }
    }

    fun cancel() {
        cancelled = true
    }

    private fun load(font: FontAttachment, index: Int) {
        val bytes = try {
            download(font.url)
        } catch (e: IOException) {
            Log.w(TAG, "字体 ${font.fileName} 下载失败", e)
            return
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "内存放不下字体 ${font.fileName}，跳过", e)
            return
        }
        if (!cancelled) receive(font.fileName ?: "font-$index", bytes)
    }

    companion object {
        private const val TAG = "SubtitleFontLoader"
        private const val THREAD_NAME = "Koi:SubtitleFonts"
        private const val TIMEOUT_MS = 60_000L

        /** 服务器取附件时要读文件，同时下太多反而拖慢它；三个一起已经比一个一个下快很多。 */
        const val MAX_PARALLEL_DOWNLOADS = 3

        /** 完整的中日韩字体也就二三十 MB，再大多半不是字体。 */
        internal const val MAX_FONT_BYTES = 64 * 1024 * 1024

        /** 读到结尾；超过 [limit] 字节时抛出 [IOException]，不接着往内存里放。服务器不一定给长度。 */
        internal fun readAtMost(input: DataReader, limit: Int): ByteArray {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer, 0, buffer.size)
                if (read == C.RESULT_END_OF_INPUT) return output.toByteArray()
                output.write(buffer, 0, read)
                if (output.size() > limit) throw IOException("超过 $limit 字节，太大")
            }
        }

        /** 用 [dataSourceFactory] 下载，请求时带上它的请求头（登录令牌）。 */
        fun downloader(dataSourceFactory: DataSource.Factory): (String) -> ByteArray = { url ->
            val dataSource = dataSourceFactory.createDataSource()
            try {
                val length = dataSource.open(DataSpec(Uri.parse(url)))
                if (length > MAX_FONT_BYTES) throw IOException("$length 字节，太大")
                readAtMost(dataSource, MAX_FONT_BYTES)
            } finally {
                try {
                    dataSource.close()
                } catch (_: IOException) {
                }
            }
        }
    }
}
