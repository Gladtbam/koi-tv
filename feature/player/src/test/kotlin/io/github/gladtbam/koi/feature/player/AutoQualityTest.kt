package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.Bandwidth
import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.VideoStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoQualityTest {

    private val settings = PlaybackSettings()

    /** 1080p、27 Mbps 的原盘。 */
    private val remux = MediaVersion(
        id = "v", name = "v", container = "mkv", sizeBytes = null, bitrate = 27_300_000,
        video = VideoStream(
            "h264",
            profile = null,
            width = 1920,
            height = 1080,
            bitDepth = 8,
            frameRate = 23.976f,
            dynamicRange = DynamicRange.SDR,
        ),
        audioTracks = emptyList(), subtitleTracks = emptyList(), defaultAudioIndex = null, defaultSubtitleIndex = null,
    )

    @Test
    fun `原画、没手动选过、开关开着时量网速，转码权限还没问到也先量着`() {
        assertTrue(AutoQuality.shouldMeasure(settings, chosen = null, picked = false, canTranscode = null))
        assertTrue(
            AutoQuality.shouldMeasure(settings, chosen = StreamQuality.AUTO, picked = false, canTranscode = true),
        )
    }

    @Test
    fun `不能转码的账号不量网速`() {
        assertFalse(AutoQuality.shouldMeasure(settings, chosen = null, picked = false, canTranscode = false))
    }

    @Test
    fun `开关关着、手动选过、画质不是原画时不量`() {
        assertFalse(
            AutoQuality.shouldMeasure(
                settings.copy(lowerQualityOnSlowNetwork = false),
                null,
                picked = false,
                canTranscode = true,
            ),
        )
        assertFalse(AutoQuality.shouldMeasure(settings, StreamQuality.AUTO, picked = true, canTranscode = true))
        assertFalse(AutoQuality.shouldMeasure(settings, StreamQuality.P720_3M, picked = false, canTranscode = true))
        // 还没开始播放第一集时按设置里的默认画质
        assertFalse(
            AutoQuality.shouldMeasure(
                settings.copy(defaultQuality = StreamQuality.P1080_10M),
                null,
                picked = false,
                canTranscode = null,
            ),
        )
    }

    @Test
    fun `不能转码的账号即使量到网速不够也不降画质`() {
        assertEquals(
            StreamQuality.P720_3M,
            AutoQuality.choose(remux, bandwidth = Bandwidth(6_200_000), canTranscode = true),
        )
        // 没问到权限时当作能转码，服务器拒绝了再退回直接播放
        assertEquals(
            StreamQuality.P720_3M,
            AutoQuality.choose(remux, bandwidth = Bandwidth(6_200_000), canTranscode = null),
        )
        assertNull(AutoQuality.choose(remux, bandwidth = Bandwidth(6_200_000), canTranscode = false))
        assertNull(AutoQuality.choose(remux, bandwidth = null, canTranscode = true))
    }
}
