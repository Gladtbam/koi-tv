package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.source.CompositeSequenceableLoaderFactory
import androidx.media3.exoplayer.source.DefaultCompositeSequenceableLoaderFactory
import androidx.media3.exoplayer.source.SequenceableLoader

/**
 * 外挂字幕下载得慢或者失败时，视频照常读。
 *
 * Media3 合并几个来源时只让读到的位置最靠前的那一个接着读，字幕还没下载好时位置一直停在开头，
 * 视频读了一点就要等它：码率高的片子开始播放、跳转后一直缓冲，字幕要重试很久时就像卡死了。
 * 这里音视频只互相等，不等字幕；字幕读到的位置不超过音视频，和原来一样不会提前占用内存。
 */
internal class SubtitleTolerantLoaders : CompositeSequenceableLoaderFactory {
    private val delegate = DefaultCompositeSequenceableLoaderFactory()

    override fun empty(): SequenceableLoader = delegate.empty()

    @Deprecated("Media3 自己也不再用")
    @Suppress("DEPRECATION")
    override fun createCompositeSequenceableLoader(vararg loaders: SequenceableLoader): SequenceableLoader =
        delegate.createCompositeSequenceableLoader(*loaders)

    override fun create(
        loaders: List<SequenceableLoader>,
        loaderTrackTypes: List<List<Int>>,
    ): SequenceableLoader {
        val merged = delegate.create(loaders, loaderTrackTypes)
        val (subtitles, media) = loaders.zip(loaderTrackTypes)
            .partition { (_, types) -> types.isNotEmpty() && types.all { it == C.TRACK_TYPE_TEXT } }
        if (subtitles.isEmpty() || media.isEmpty()) return merged
        return Loader(merged, media.map { it.first }, subtitles.map { it.first })
    }

    /**
     * 要不要接着读由 [merged] 报告的位置决定，里面算上字幕：缓冲已经满了、刚换了字幕时，也要能去读字幕。
     */
    private class Loader(
        private val merged: SequenceableLoader,
        private val media: List<SequenceableLoader>,
        private val subtitles: List<SequenceableLoader>,
    ) : SequenceableLoader by merged {

        override fun continueLoading(loadingInfo: LoadingInfo): Boolean {
            var madeProgress = false
            do {
                val mediaPosition = media.map { it.nextLoadPositionUs }.filter { it != C.TIME_END_OF_SOURCE }.minOrNull()
                val limit = maxOf(mediaPosition ?: Long.MAX_VALUE, loadingInfo.playbackPositionUs)
                // 每一个都要问到，不能有一个能读就停
                val progressed = (media + subtitles)
                    .filter { it.nextLoadPositionUs != C.TIME_END_OF_SOURCE && it.nextLoadPositionUs <= limit }
                    .count { it.continueLoading(loadingInfo) } > 0
                madeProgress = madeProgress || progressed
            } while (progressed)
            return madeProgress
        }
    }
}
