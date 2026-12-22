package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/**
 * HDR 视频怎么播。盒子能解、电视不支持时，系统会把画面转成 SDR，转得不好就会发灰；
 * 这时可以让解码器直接输出 SDR，或者交给服务器转。
 */
@Serializable
enum class HdrVideoMode {
    /** 电视不支持 HDR、解码器又能转时在本机转为 SDR，否则原样播放。 */
    AUTO,

    /** 始终原样播放：电视其实支持 HDR、系统却报告不支持时用。 */
    ORIGINAL,

    /** 让解码器输出 SDR。解码器不支持时交给服务器转码，账号没有视频转码权限时原样播放。 */
    SDR_ON_DEVICE,

    /** HDR 视频都请服务器转码成 SDR 的 H.264。要账号有视频转码权限；颜色是否正常取决于服务器有没有开色调映射。 */
    SDR_ON_SERVER,
}

/** HDR10、HDR10+、HLG 和杜比视界；兼容层是 SDR 的杜比视界在不支持杜比视界的设备上按 SDR 播放，不算。 */
val DynamicRange.isHdr: Boolean
    get() = this != DynamicRange.SDR && this != DynamicRange.DOLBY_VISION_SDR && this != DynamicRange.UNKNOWN
