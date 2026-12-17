package io.github.gladtbam.koi.core.ui

import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.VideoStream
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaLabelsTest {

    private fun video(width: Int?, height: Int?) =
        VideoStream(codec = "hevc", profile = null, width = width, height = height, bitDepth = 10, frameRate = null, dynamicRange = DynamicRange.SDR)

    @Test
    fun `宽银幕按宽度归到 4K`() {
        assertEquals("4K", resolutionLabel(video(3840, 1600)))
        assertEquals("1080p", resolutionLabel(video(1920, 800)))
        assertEquals("720p", resolutionLabel(video(1280, 720)))
        assertEquals("480p", resolutionLabel(video(720, 480)))
        assertNull(resolutionLabel(video(null, null)))
    }

    @Test
    fun `语言代码转成语言名，B 类代码也认得`() {
        assertEquals("Japanese", languageDisplayName("jpn", Locale.ENGLISH))
        assertEquals("Chinese", languageDisplayName("chi", Locale.ENGLISH))
        assertEquals("Chinese", languageDisplayName("zho", Locale.ENGLISH))
        assertEquals("German", languageDisplayName("ger", Locale.ENGLISH))
        assertEquals("English", languageDisplayName("en", Locale.ENGLISH))
    }

    @Test
    fun `认不出的语言代码原样返回，空代码返回空`() {
        assertEquals("xyz", languageDisplayName("xyz", Locale.ENGLISH))
        assertNull(languageDisplayName(" ", Locale.ENGLISH))
        assertNull(languageDisplayName(null, Locale.ENGLISH))
    }

    @Test
    fun `音频格式标出 Atmos 和 DTS 细分类型`() {
        assertEquals("TrueHD Atmos", audioFormatLabel("truehd", "TrueHD + Atmos"))
        assertEquals("DTS-HD MA", audioFormatLabel("dts", "DTS-HD MA"))
        assertEquals("DTS", audioFormatLabel("dts", null))
        assertEquals("PCM", audioFormatLabel("pcm_s24le", null))
        assertEquals("5.1", channelsLabel(6))
        assertNull(channelsLabel(null))
    }

    @Test
    fun `字幕格式统一叫法`() {
        assertEquals("ASS", subtitleFormatLabel("ass"))
        assertEquals("SRT", subtitleFormatLabel("subrip"))
        assertEquals("PGS", subtitleFormatLabel("PGSSUB"))
        assertEquals("VobSub", subtitleFormatLabel("dvdsub"))
    }

    @Test
    fun `播放位置不到一小时不显示小时`() {
        assertEquals("12:34", positionText(754_000))
        assertEquals("1:02:03", positionText(3_723_000))
    }
}
