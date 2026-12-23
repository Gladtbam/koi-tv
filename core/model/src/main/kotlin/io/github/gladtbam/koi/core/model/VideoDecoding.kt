package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 视频由谁来解码，播放时在画面面板里选，按剧记住。 */
@Serializable
enum class VideoDecoding {
    /** 设备能硬解就硬解，不能就软解，再不行请服务器转码。 */
    AUTO,

    /** 用 Koi 的 FFmpeg 软解：设备的解码器花屏、发绿却不报错时用。只支持 FFmpeg 编进去的格式，1080p30 以内。 */
    SOFTWARE,

    /** 请服务器转码。要账号有视频转码权限。 */
    SERVER,
}
