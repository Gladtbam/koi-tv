package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 解码后的声音最多输出几个声道。有的设备报告的声道比实际能输出的多，多出来的声道就听不到了。 */
@Serializable
enum class PcmChannels(
    /** 更多声道的先混成这么多；[AUTO] 不混，为 null。 */
    val maxChannels: Int?,
) {
    AUTO(null),
    STEREO(2),
    SURROUND_5_1(6),
}
