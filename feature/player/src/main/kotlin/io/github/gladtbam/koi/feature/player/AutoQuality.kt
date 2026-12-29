package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.measuresBandwidth
import io.github.gladtbam.koi.core.model.Bandwidth
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.qualityForBandwidth

/** 网速不够时自动降画质的判断。 */
internal object AutoQuality {

    /** 开始播放前要不要量网速，和详情页先量网速用同一条规则，见 [measuresBandwidth]。 */
    fun shouldMeasure(
        settings: PlaybackSettings,
        chosen: StreamQuality?,
        picked: Boolean,
        canTranscode: Boolean?,
    ): Boolean = settings.measuresBandwidth(chosen, picked, canTranscode)

    /** 网速是 [bandwidth] 时自动选的画质。账号不能转码时服务器不会转，降不了，为 null。 */
    fun choose(version: MediaVersion, bandwidth: Bandwidth?, canTranscode: Boolean?): StreamQuality? =
        if (bandwidth == null || canTranscode == false) null else version.qualityForBandwidth(bandwidth)

    /** 原文件几个连接一起读得过来、但设备播不了，要请服务器转时用的画质：转出来的流只有一个连接。 */
    fun chooseForStream(version: MediaVersion, bandwidth: Bandwidth?, canTranscode: Boolean?): StreamQuality? =
        choose(version, bandwidth?.let { Bandwidth(it.single) }, canTranscode)
}
