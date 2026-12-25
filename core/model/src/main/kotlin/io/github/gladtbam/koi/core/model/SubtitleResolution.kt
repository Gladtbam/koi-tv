package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** ASS 字幕渲染的分辨率。按像素数限制：画面比 16:9 宽的片子，字幕层的宽可以超过这里的宽。 */
@Serializable
enum class SubtitleResolution(
    /** 最多多少像素；[AUTO] 由设备档位决定，为 null。 */
    val maxPixels: Int?,
) {
    AUTO(null),
    P720(1280 * 720),
    P1080(1920 * 1080),
    P2160(3840 * 2160),
}
