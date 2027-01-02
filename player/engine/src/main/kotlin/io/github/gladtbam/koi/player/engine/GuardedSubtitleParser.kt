package io.github.gladtbam.koi.player.engine

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser
import java.util.zip.Inflater

/**
 * 图形字幕（PGS、VobSub、DVB）的解析器外面的一层：解压，跳过要的内存太多的。
 *
 * MKV 里的常常每组单独用 zlib 压缩，见 [KoiMatroskaExtractor]；不是压缩数据、压缩数据坏了时原样交给解析器。
 *
 * 字幕里写的宽高可能是坏的，Media3 照着分配内存（PGS 由 [PgsDecoder] 自己挡住）。别的异常 Media3 会跳过这一条，
 * 内存不够却当作读文件出错；片子里的字幕和视频一起读，坏一张图整部片就放不了。
 */
@OptIn(UnstableApi::class)
internal class GuardedSubtitleParser(private val delegate: SubtitleParser) : SubtitleParser by delegate {

    private val inflater = Inflater()
    private var inflated = ParsableByteArray()

    override fun parse(
        data: ByteArray,
        offset: Int,
        length: Int,
        outputOptions: SubtitleParser.OutputOptions,
        output: Consumer<CuesWithTiming>,
    ) {
        try {
            val input = ParsableByteArray(data, offset + length).apply { position = offset }
            if (Util.maybeInflate(input, inflated, inflater)) {
                delegate.parse(inflated.data, 0, inflated.limit(), outputOptions, output)
            } else {
                delegate.parse(data, offset, length, outputOptions, output)
            }
        } catch (e: OutOfMemoryError) {
            // 解不完的压缩数据会把它撑得很大，留着的话视频就没有内存可用
            inflated = ParsableByteArray()
            Log.w("GuardedSubtitleParser", "Skipping a subtitle that needs too much memory", e)
        }
    }

    // Java 接口的默认方法不会自动转给 delegate
    override fun reset() = delegate.reset()
}
