package io.github.gladtbam.koi.player.engine

import android.content.Context
import androidx.media3.datasource.DataSource

/** 一个播放器从哪里读视频：断网重连、多连接和存储空间里的缓冲一层层套在外面，[loading] 是用哪几层。 */
internal class VideoSources(
    context: Context,
    http: HttpSources,
    loading: VideoLoading,
    deviceTier: DeviceTier,
    memoryClass: Int,
) {
    val downloadSpeed = DownloadSpeed()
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
}
