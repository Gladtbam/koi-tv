package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser

/**
 * 一个 MKV 文件里各条字幕的解析器，由 [factory] 创建。
 *
 * 图形字幕（PGS、DVB）的画面一组接一组，后面的常常只写和前面不同的，解析器要记着前面给过的图片。所以：
 * - 跳转以后要 [reset]，Media3 的 MKV 解析器不做这件事，会拿跳转之前的图片来画；
 * - 单独读来的那几组（见 [EarlierLines]）在文件里排在前面，却常常晚到，放到正在读的里面会弄乱它，
 *   所以 [addingEarlier] 时交给另一个解析器。
 */
@OptIn(UnstableApi::class)
internal class MatroskaSubtitleParsers(private val factory: SubtitleParser.Factory) :
    SubtitleParser.Factory by factory {
    private val parsers = mutableListOf<SubtitleParser>()

    /** 现在交来的是单独读来的。 */
    var addingEarlier = false

    override fun create(format: Format): SubtitleParser = when (format.sampleMimeType) {
        MimeTypes.APPLICATION_PGS -> {
            val reading = KoiPgsParser()
            val earlier = KoiPgsParser()
            TwoPlaces(GuardedSubtitleParser(reading), GuardedSubtitleParser(earlier)) { reading.fillFrom(earlier) }
        }
        MimeTypes.APPLICATION_DVBSUBS -> TwoPlaces(factory.create(format), factory.create(format))
        else -> factory.create(format)
    }.also(parsers::add)

    fun reset() {
        addingEarlier = false
        parsers.forEach(SubtitleParser::reset)
    }

    /** 读到的地方用 [reading]，单独读来的用 [earlier]，每读来一组就叫一次 [onEarlier]。 */
    private inner class TwoPlaces(
        private val reading: SubtitleParser,
        private val earlier: SubtitleParser,
        private val onEarlier: () -> Unit = {},
    ) : SubtitleParser {
        override fun getCueReplacementBehavior(): Int = reading.cueReplacementBehavior

        override fun parse(
            data: ByteArray,
            offset: Int,
            length: Int,
            outputOptions: SubtitleParser.OutputOptions,
            output: Consumer<CuesWithTiming>,
        ) {
            (if (addingEarlier) earlier else reading).parse(data, offset, length, outputOptions, output)
            if (addingEarlier) onEarlier()
        }

        override fun reset() {
            reading.reset()
            earlier.reset()
        }
    }
}
