package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.StreamKey
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator

/**
 * 一条外挂字幕。它重新下载时不带着视频一起跳；字幕错开了时间（[delay]）时，跳转后从该显示的那一句开始给。
 *
 * 不知道文件多大时（请求失败、服务器没给长度），Media3 重试时当成直播：从 0 重新读，读到后让整个播放跳到 0。
 * 单独播放一个文件时没错，和视频合在一起后，字幕第一次没下载成、重试成功的那一刻，片子就从头放了。
 */
internal class ExternalSubtitleSource(source: MediaSource, private val delay: SubtitleDelay) : WrappingMediaSource(source) {

    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod =
        ExternalSubtitlePeriod(super.createPeriod(id, allocator, startPositionUs), delay)

    override fun releasePeriod(mediaPeriod: MediaPeriod) =
        super.releasePeriod((mediaPeriod as ExternalSubtitlePeriod).period)
}

/**
 * 对外都按视频的时间说，[period] 里是字幕文件自己的时间，按 [delay] 换算。不换算的话，字幕往后挪了几十秒时，
 * 每次跳转后都要等几十秒才有字幕：播放器只要从视频位置往后的，前面那几句当作过去了。
 */
internal class ExternalSubtitlePeriod(val period: MediaPeriod, private val delay: SubtitleDelay) : MediaPeriod by period {

    private fun subtitleUs(positionUs: Long): Long = (positionUs - delay.atUs(positionUs)).coerceAtLeast(0)

    /** [period] 照做时回原来的位置，合并时几条要一致。 */
    private inline fun moveTo(positionUs: Long, move: (Long) -> Long): Long {
        val wanted = subtitleUs(positionUs)
        val actual = move(wanted)
        return if (actual == wanted) positionUs else actual
    }

    private fun videoUs(subtitleUs: Long): Long =
        if (subtitleUs == C.TIME_END_OF_SOURCE) subtitleUs else delay.timing.videoUsAt(subtitleUs).coerceAtLeast(0)

    override fun selectTracks(
        selections: Array<out ExoTrackSelection?>,
        mayRetainStreamFlags: BooleanArray,
        streams: Array<out SampleStream?>,
        streamResetFlags: BooleanArray,
        positionUs: Long,
    ): Long = moveTo(positionUs) { period.selectTracks(selections, mayRetainStreamFlags, streams, streamResetFlags, it) }

    override fun seekToUs(positionUs: Long): Long = moveTo(positionUs) { period.seekToUs(it) }

    override fun discardBuffer(positionUs: Long, toKeyframe: Boolean) = period.discardBuffer(subtitleUs(positionUs), toKeyframe)

    override fun getBufferedPositionUs(): Long = videoUs(period.bufferedPositionUs)

    override fun getNextLoadPositionUs(): Long = videoUs(period.nextLoadPositionUs)

    /**
     * 照样要问 [period]：它等着这一问，问过才把重新读到的字幕交出来。
     * 字幕是整个文件从头读的，不管视频放到哪，要显示哪一句都在里面，所以不用跳。
     */
    override fun readDiscontinuity(): Long {
        period.readDiscontinuity()
        return C.TIME_UNSET
    }

    // 合并时按收到的对象认是哪一个，要换成自己
    override fun prepare(callback: MediaPeriod.Callback, positionUs: Long) = period.prepare(
        object : MediaPeriod.Callback {
            override fun onPrepared(mediaPeriod: MediaPeriod) = callback.onPrepared(this@ExternalSubtitlePeriod)

            override fun onContinueLoadingRequested(source: MediaPeriod) =
                callback.onContinueLoadingRequested(this@ExternalSubtitlePeriod)
        },
        subtitleUs(positionUs),
    )

    // Kotlin 的委托不包括 Java 接口的默认方法
    override fun getStreamKeys(trackSelections: List<ExoTrackSelection>): List<StreamKey> = period.getStreamKeys(trackSelections)

    @OptIn(ExperimentalApi::class)
    override fun setUsesStreamPrerollFlags() = period.setUsesStreamPrerollFlags()

    override fun setEndPositionUs(endPositionUs: Long): Long = period.setEndPositionUs(endPositionUs)
}
