package io.github.gladtbam.koi.core.ui

import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.VideoStream
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaLabelsTest {

    private fun video(width: Int?, height: Int?) = VideoStream(
        codec = "hevc",
        profile = null,
        width = width,
        height = height,
        bitDepth = 10,
        frameRate = null,
        dynamicRange = DynamicRange.SDR,
    )

    @Test
    fun `宽银幕按宽度归到 4K`() {
        assertEquals("4K", resolutionLabel(video(3840, 1600)))
        assertEquals("1080p", resolutionLabel(video(1920, 800)))
        assertEquals("720p", resolutionLabel(video(1280, 720)))
        assertEquals("480p", resolutionLabel(video(720, 480)))
        assertNull(resolutionLabel(video(null, null)))
    }

    @Test
    fun `语言代码转成 Locale，B 类和 T 类代码都认得`() {
        assertEquals(Locale.JAPANESE, languageLocale("jpn"))
        assertEquals(Locale.CHINESE, languageLocale("chi"))
        assertEquals(Locale.CHINESE, languageLocale("zho"))
        assertEquals(Locale.GERMAN, languageLocale("ger"))
        assertEquals(Locale.ENGLISH, languageLocale("en"))
        assertEquals(Locale.ENGLISH, languageLocale(" ENG "))
    }

    @Test
    fun `文字和地区保留下来`() {
        // Jellyfin 给外挂字幕的代码来自文件名，大小写不定，比如 zh-Hant.srt 给的是 zh-hant
        assertEquals(Locale.forLanguageTag("zh-Hant"), languageLocale("zh-hant"))
        assertEquals(Locale.forLanguageTag("zh-Hans"), languageLocale("zh-Hans"))
        assertEquals(Locale.forLanguageTag("zh-TW"), languageLocale("zh-tw"))
        assertEquals(Locale.forLanguageTag("zh-CN"), languageLocale("zh_CN"))
        assertEquals(Locale.forLanguageTag("zh-TW"), languageLocale("chi-TW"))
        assertEquals(Locale.forLanguageTag("zh-Hant-TW"), languageLocale("zh-Hant-TW"))
        assertEquals(Locale.forLanguageTag("pt-BR"), languageLocale("pt-BR"))
        assertEquals(Locale.forLanguageTag("es-419"), languageLocale("es-419"))
    }

    @Test
    fun `看不懂的子标签不要`() {
        assertEquals(Locale.CHINESE, languageLocale("zh-yue"))
        assertEquals(Locale.JAPANESE, languageLocale("ja-x-fansub"))
    }

    @Test
    fun `认不出的语言代码原样返回，空代码返回空`() {
        assertNull(languageLocale("xyz-tw"))
        assertNull(languageLocale("xx"))
        assertEquals("xyz-tw", languageDisplayName("xyz-tw", Locale.ENGLISH))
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
    fun `视频编码统一叫法`() {
        assertEquals("H.264", videoFormatLabel("h264"))
        assertEquals("HEVC", videoFormatLabel("hevc"))
        assertEquals("VC-1", videoFormatLabel("VC1"))
        assertEquals("RV40", videoFormatLabel("rv40"))
        assertNull(videoFormatLabel(null))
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
