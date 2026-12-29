package io.github.gladtbam.koi.player.engine

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser

/**
 * 跳过尺寸写坏了的图形字幕（PGS、VobSub、DVB）。
 *
 * Media3 按字幕里写的宽高分配内存，PGS 最大能写到 65535×65535，一次要十几 GB。别的异常 Media3 会跳过这一条，
 * 内存不够却当作读文件出错；片子里的字幕和视频一起读，坏一张图整部片就放不了。
 */
@OptIn(UnstableApi::class)
internal class GuardedSubtitleParser(private val delegate: SubtitleParser, private val isPgs: Boolean) :
    SubtitleParser by delegate {

    override fun parse(
        data: ByteArray,
        offset: Int,
        length: Int,
        outputOptions: SubtitleParser.OutputOptions,
        output: Consumer<CuesWithTiming>,
    ) {
        // 大得离谱但分得到内存的也不行，会挤掉视频的缓冲
        if (isPgs && !PgsImages.fit(data, offset, length)) return
        try {
            delegate.parse(data, offset, length, outputOptions, output)
        } catch (e: OutOfMemoryError) {
            Log.w("GuardedSubtitleParser", "Skipping a subtitle that needs too much memory", e)
        }
    }

    // Java 接口的默认方法不会自动转给 delegate
    override fun reset() = delegate.reset()
}

/** PGS 一组画面里的图片段。 */
internal object PgsImages {
    private const val SECTION_HEADER = 3
    private const val SECTION_IMAGE = 0x15

    /** 图片段：编号 2 字节、版本 1、标志 1，第一段接着是总长度 3、宽 2、高 2。 */
    private const val FLAGS_OFFSET = 3
    private const val FLAG_FIRST = 0x80
    private const val WIDTH_OFFSET = 7
    private const val IMAGE_HEADER = 11

    /** 4K 画面那么大。PGS 的画面最大 1920×1080，留些余地。 */
    private const val MAX_PIXELS = 3840 * 2160

    /** [data] 里每一张图都在合理的大小以内。段的长度对不上时后面的不看了，Media3 也读到那里为止。 */
    fun fit(data: ByteArray, offset: Int, length: Int): Boolean {
        val end = offset + length
        var position = offset
        while (end - position >= SECTION_HEADER) {
            val size = data.unsignedShort(position + 1)
            val body = position + SECTION_HEADER
            if (size > end - body) return true
            val isFirst = size >= IMAGE_HEADER && data[body + FLAGS_OFFSET].toInt() and FLAG_FIRST != 0
            if (data[position].toInt() == SECTION_IMAGE && isFirst) {
                val pixels = data.unsignedShort(body + WIDTH_OFFSET)
                    .toLong() * data.unsignedShort(body + WIDTH_OFFSET + 2)
                if (pixels > MAX_PIXELS) return false
            }
            position = body + size
        }
        return true
    }

    private fun ByteArray.unsignedShort(at: Int): Int =
        (this[at].toInt() and 0xFF shl 8) or (this[at + 1].toInt() and 0xFF)
}
