package io.github.gladtbam.koi.player.engine

import android.content.Context
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import io.github.gladtbam.koi.core.model.BufferSize

/** 一个播放器从哪里读视频：断网重连、多连接和存储空间里的缓冲一层层套在外面，[loading] 是用哪几层。 */
internal class VideoSources(
    context: Context,
    http: HttpSources,
    loading: VideoLoading,
    private val deviceTier: DeviceTier,
    private val memoryClass: Int,
) {
    val downloadSpeed = DownloadSpeed(isFilling = { storage?.isFilling() == true })
    val recovery = NetworkRecovery(onDownloaded = downloadSpeed::add)

    /** 打开了多连接加载时才有。 */
    val parallel: ParallelLoading? =
        if (loading.parallel) ParallelLoading(ParallelLimits.of(deviceTier, memoryClass)) else null

    /** 提前下载到存储空间里时才有。 */
    val storage: StorageBuffering? =
        if (loading.toStorage) StorageBuffering(context, loading.volumeId, loading.bitrate?.let { it / 8L }) else null

    val factory: DataSource.Factory = run {
        val video = http.video(recovery)
        val server = parallel?.let { ParallelDataSource.Factory(video, it) } ?: video
        http.withLocalFiles(storage?.let { DiskBufferDataSource.Factory(server, it) } ?: server)
    }

    fun loadControl(chosen: BufferSize, bytes: Int) =
        loadControl(deviceTier, chosen, bytes, memoryClass, downloadSpeed::onWanted)

    /** 看着 [player] 缓冲到哪一步。[longerRebuffer] 为 true 时，连着卡住几次就用 [hold] 拦着它多攒一会儿。 */
    fun meter(player: Player, hold: PlaybackHold, longerRebuffer: Boolean) = BufferingMeter(
        player,
        downloadSpeed,
        RebufferPatience().takeIf { longerRebuffer },
        hold,
        storage?.let {
            StorageAhead({ it.millisAhead(player.duration.coerceAtLeast(0)) }, it::isFilling, it::isComplete)
        },
        isReconnecting = recovery.reconnecting::value,
    )
}
