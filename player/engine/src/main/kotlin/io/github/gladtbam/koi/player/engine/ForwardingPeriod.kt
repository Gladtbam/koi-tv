package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.StreamKey
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.trackselection.ExoTrackSelection

/** 什么都照 [period] 做，子类改其中几样。对播放器报的是自己，不是 [period]：它按收到的对象认是哪一个。 */
internal abstract class ForwardingPeriod(val period: MediaPeriod) : MediaPeriod by period {

    override fun prepare(callback: MediaPeriod.Callback, positionUs: Long) = period.prepare(
        object : MediaPeriod.Callback {
            override fun onPrepared(mediaPeriod: MediaPeriod) = callback.onPrepared(this@ForwardingPeriod)

            override fun onContinueLoadingRequested(source: MediaPeriod) =
                callback.onContinueLoadingRequested(this@ForwardingPeriod)
        },
        positionUs,
    )

    // Kotlin 的委托不包括 Java 接口的默认方法
    override fun getStreamKeys(trackSelections: List<ExoTrackSelection>): List<StreamKey> =
        period.getStreamKeys(trackSelections)

    @OptIn(ExperimentalApi::class)
    override fun setUsesStreamPrerollFlags() = period.setUsesStreamPrerollFlags()

    override fun setEndPositionUs(endPositionUs: Long): Long = period.setEndPositionUs(endPositionUs)
}
