package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/**
 * HDR 视频怎么播。Koi 只看设备能不能解码 HDR，不知道接的电视支不支持：
 * 盒子能解、电视不支持时，画面会发灰，这时可以改成交给服务器转为 SDR。
 */
@Serializable
enum class HdrVideoMode {
    /** 设备能解码就直接播放 HDR。 */
    AUTO,

    /** HDR 视频都请服务器转码成 SDR 的 H.264。要账号有视频转码权限；颜色是否正常取决于服务器有没有开色调映射。 */
    SDR_ON_SERVER,
}

/** HDR10、HDR10+、HLG 和杜比视界；兼容层是 SDR 的杜比视界在不支持杜比视界的设备上按 SDR 播放，不算。 */
val DynamicRange.isHdr: Boolean
    get() = this != DynamicRange.SDR && this != DynamicRange.DOLBY_VISION_SDR && this != DynamicRange.UNKNOWN
