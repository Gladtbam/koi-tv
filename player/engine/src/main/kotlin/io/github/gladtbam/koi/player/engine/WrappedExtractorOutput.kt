package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractor
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.SeekMap

/** 在每个解析器和播放器之间加一层 [wrap]，用来记下或者改动解析出来的内容。 */
@OptIn(UnstableApi::class)
internal fun ExtractorsFactory.wrappingOutput(wrap: (ExtractorOutput) -> ExtractorOutput): ExtractorsFactory =
    ExtractorsFactory {
        createExtractors().map { OutputWrappingExtractor(it, wrap) }.toTypedArray<Extractor>()
    }

@OptIn(UnstableApi::class)
private class OutputWrappingExtractor(delegate: Extractor, private val wrap: (ExtractorOutput) -> ExtractorOutput) :
    ForwardingExtractor(delegate) {
    override fun init(output: ExtractorOutput) = super.init(wrap(output))
}

/** 把跳转索引也告诉 [onSeekMap]。 */
@OptIn(UnstableApi::class)
internal class SeekMapOutput(val delegate: ExtractorOutput, private val onSeekMap: (SeekMap) -> Unit) :
    ForwardingExtractorOutput(delegate) {
    override fun seekMap(seekMap: SeekMap) {
        onSeekMap(seekMap)
        super.seekMap(seekMap)
    }
}
