package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.SniffFailure

/** 在每个解析器和播放器之间加一层 [wrap]，用来记下或者改动解析出来的内容。 */
@OptIn(UnstableApi::class)
internal fun ExtractorsFactory.wrappingOutput(wrap: (ExtractorOutput) -> ExtractorOutput): ExtractorsFactory =
    ExtractorsFactory {
        createExtractors().map { OutputWrappingExtractor(it, wrap) }.toTypedArray<Extractor>()
    }

@OptIn(UnstableApi::class)
private class OutputWrappingExtractor(
    private val delegate: Extractor,
    private val wrap: (ExtractorOutput) -> ExtractorOutput,
) : Extractor by delegate {
    override fun init(output: ExtractorOutput) = delegate.init(wrap(output))

    // Kotlin 的委托不包括 Java 接口的默认方法
    override fun getSniffFailureDetails(): List<SniffFailure> = delegate.sniffFailureDetails

    override fun getUnderlyingImplementation(): Extractor = delegate.underlyingImplementation
}
