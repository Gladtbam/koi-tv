package io.github.gladtbam.koi.player.engine

/** 平时读得怎么样：下载时有多快 [bytesPerSecond]（不在下载时为 null），前面缓冲了多长，画面丢了几帧。 */
data class LoadingState(val bytesPerSecond: Long?, val bufferedMillis: Long, val droppedFrames: Int)

/** 现在读得怎么样。在主线程上读。 */
fun KoiPlayback.loading(): LoadingState {
    val ahead = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0) + storedMillis
    // 后面的全读完了，不再下载，不能写成网速是 0
    val complete = player.duration.let { it > 0 && player.currentPosition + ahead >= it }
    return LoadingState(
        bytesPerSecond = bufferingMeter.downloadSpeed.takeUnless { complete },
        bufferedMillis = ahead,
        droppedFrames = player.videoDecoderCounters?.droppedBufferCount ?: 0,
    )
}
