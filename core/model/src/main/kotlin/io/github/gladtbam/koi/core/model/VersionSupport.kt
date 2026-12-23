package io.github.gladtbam.koi.core.model

/** 这台设备怎么播一个版本（[MediaVersion]），一部片有几个版本时用来挑。 */
data class VersionSupport(
    /** 能直接播放原文件，不用服务器转。 */
    val direct: Boolean,
    /** 请服务器转时视频要重新编码；只换容器、只处理音频时为 false。 */
    val reencodes: Boolean,
    /** 是 HDR 视频，但电视显示不了 HDR：画面要转成 SDR，或者发灰。 */
    val losesHdr: Boolean,
    /** 设备硬解不了，要用 FFmpeg 软解。 */
    val software: Boolean = false,
)

/** 分辨率档位（行数）：按宽度判断，宽银幕（比如 3840×1600）也算 2160。不知道大小时为 null。 */
val VideoStream.resolutionTier: Int?
    get() {
        val width = width ?: 0
        val height = height ?: 0
        return when {
            width >= 3200 || height >= 2000 -> 2160
            width >= 2400 || height >= 1400 -> 1440
            width >= 1800 || height >= 1000 -> 1080
            width >= 1200 || height >= 700 -> 720
            else -> height.takeIf { it > 0 }
        }
    }
