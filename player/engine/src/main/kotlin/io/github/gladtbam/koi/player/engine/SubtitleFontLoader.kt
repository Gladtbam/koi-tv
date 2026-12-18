package io.github.gladtbam.koi.player.engine

import android.net.Uri
import android.util.Log
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import io.github.gladtbam.koi.core.model.FontAttachment
import io.github.peerless2012.ass.media.AssHandler
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 服务器转码时，片子里的字体不在流里，要单独下载交给 libass。
 *
 * 字体要在 libass 建第一条 ASS 字幕轨之前交进去，否则用不上，所以字幕开始读之前先调用 [awaitLoaded] 等它下载完。
 * 服务器第一次取附件要先读一遍整个文件，可能要十几秒；等太久就不等了，字幕先用替代字体显示。
 */
internal class SubtitleFontLoader(
    private val dataSourceFactory: DataSource.Factory,
    private val fonts: List<FontAttachment>,
    private val assHandler: AssHandler,
) {
    private val loaded = CountDownLatch(1)

    @Volatile
    private var cancelled = false

    fun start() {
        if (fonts.isEmpty()) {
            loaded.countDown()
            return
        }
        Thread({
            try {
                fonts.forEachIndexed { index, font -> if (!cancelled) load(font, index) }
            } finally {
                loaded.countDown()
            }
        }, THREAD_NAME).start()
    }

    /** 在读字幕的线程上调用。 */
    fun awaitLoaded() {
        if (!loaded.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            Log.w(TAG, "字体 ${TIMEOUT_SECONDS}s 内没下载完，先不等了")
        }
    }

    fun cancel() {
        cancelled = true
    }

    private fun load(font: FontAttachment, index: Int) {
        val dataSource = dataSourceFactory.createDataSource()
        try {
            dataSource.open(DataSpec(Uri.parse(font.url)))
            val bytes = DataSourceUtil.readToEnd(dataSource)
            if (bytes.size > MAX_FONT_BYTES) {
                Log.w(TAG, "字体 ${font.fileName} 有 ${bytes.size} 字节，太大，跳过")
                return
            }
            if (!cancelled) assHandler.addFont(font.fileName ?: "font-$index", bytes)
        } catch (e: IOException) {
            Log.w(TAG, "字体 ${font.fileName} 下载失败", e)
        } finally {
            try {
                dataSource.close()
            } catch (_: IOException) {
            }
        }
    }

    private companion object {
        const val TAG = "SubtitleFontLoader"
        const val THREAD_NAME = "Koi:SubtitleFonts"
        const val TIMEOUT_SECONDS = 60L

        /** 完整的中日韩字体也就二三十 MB，再大多半不是字体。 */
        const val MAX_FONT_BYTES = 64 * 1024 * 1024
    }
}
