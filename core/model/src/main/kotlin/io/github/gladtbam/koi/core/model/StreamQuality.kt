package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/**
 * 播放画质。[AUTO] 能直接播放就播原文件；其余是上限，原文件超过时请服务器转成不超过它的流，
 * 没超过时照样直接播放。网络慢、在外面看时用。
 */
@Serializable
enum class StreamQuality(
    /** 画面高度上限，null 表示不限。 */
    val maxHeight: Int?,
    /** 每秒比特数上限（视频加音频），null 表示不限。 */
    val maxBitrate: Int?,
) {
    AUTO(null, null),
    P1080_20M(1080, 20_000_000),
    P1080_10M(1080, 10_000_000),
    P720_6M(720, 6_000_000),
    P720_3M(720, 3_000_000),
    P480_1M5(480, 1_500_000),
    ;

    /** 画面宽度上限，按 16:9 算；更宽的片子（比如 2.39:1）高度会小一些。 */
    val maxWidth: Int? get() = maxHeight?.let { it * 16 / 9 }

    /**
     * 原文件没超过这个上限，不用转码。码率不知道时当作超过：交给服务器判断，
     * 服务器发现没超过时会原样转发视频。
     */
    fun fits(version: MediaVersion): Boolean {
        if (this == AUTO) return true
        val video = version.video
        val width = video?.width
        val height = video?.height
        val capWidth = maxWidth
        if (width != null && capWidth != null && width > capWidth) return false
        if (height != null && maxHeight != null && height > maxHeight) return false
        val bitrate = version.bitrate ?: return false
        return maxBitrate == null || bitrate <= maxBitrate
    }
}

/** 播放时可选的画质：[StreamQuality.AUTO]，加上会比原文件低的那些；原文件本来就没超过的上限选了也没区别，不列出来。 */
fun MediaVersion.qualityOptions(): List<StreamQuality> =
    StreamQuality.entries.filter { it == StreamQuality.AUTO || !it.fits(this) }
