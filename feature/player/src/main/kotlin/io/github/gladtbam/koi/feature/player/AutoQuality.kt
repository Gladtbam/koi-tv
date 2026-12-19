package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.qualityForBandwidth

/** 网速不够时自动降画质的判断。 */
internal object AutoQuality {

    /**
     * 开始播放前要不要量网速：设置里开着、画质是原画、播放中没手动选过画质，账号也不是确定不能转码。
     * [canTranscode] 为 null 表示还没从服务器读到，当作能转码。
     */
    fun shouldMeasure(settings: PlaybackSettings, chosen: StreamQuality?, picked: Boolean, canTranscode: Boolean?): Boolean =
        settings.lowerQualityOnSlowNetwork &&
            !picked &&
            canTranscode != false &&
            (chosen ?: settings.defaultQuality) == StreamQuality.AUTO

    /** 网速约 [bandwidth] 时自动选的画质。账号不能转码时服务器不会转，降不了，为 null。 */
    fun choose(version: MediaVersion, bandwidth: Long?, canTranscode: Boolean?): StreamQuality? =
        if (bandwidth == null || canTranscode == false) null else version.qualityForBandwidth(bandwidth)
}
