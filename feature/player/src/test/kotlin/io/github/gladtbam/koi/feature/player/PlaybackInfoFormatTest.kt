package io.github.gladtbam.koi.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackInfoFormatTest {

    @Test
    fun `帧率去掉多余的小数`() {
        assertEquals("23.976", PlaybackInfoFormat.frameRate(23.976025f))
        assertEquals("24", PlaybackInfoFormat.frameRate(24f))
        assertEquals("59.94", PlaybackInfoFormat.frameRate(59.94006f))
        assertEquals("60", PlaybackInfoFormat.frameRate(60.000004f))
    }

    @Test
    fun `采样率写成 kHz`() {
        assertEquals("48 kHz", PlaybackInfoFormat.sampleRate(48_000))
        assertEquals("44.1 kHz", PlaybackInfoFormat.sampleRate(44_100))
    }

    @Test
    fun `码率和大小`() {
        assertEquals("12.3 Mbps", PlaybackInfoFormat.bitrate(12_345_678))
        assertEquals("640 kbps", PlaybackInfoFormat.bitrate(640_000))
        assertEquals("1.50 GB", PlaybackInfoFormat.size(1_610_612_736L))
        assertEquals("700.0 MB", PlaybackInfoFormat.size(734_003_200L))
    }

    @Test
    fun `常见的多声道写成布局`() {
        assertEquals("5.1", PlaybackInfoFormat.channelLayout(6))
        assertEquals("7.1", PlaybackInfoFormat.channelLayout(8))
        assertNull(PlaybackInfoFormat.channelLayout(2))
    }

    @Test
    fun `报告按节列出，接续行缩进`() {
        val report = PlaybackInfoFormat.report(
            title = "Koi 诊断报告",
            header = listOf(InfoRow("条目", "朝花夕誓")),
            sections = listOf(
                InfoSection("字幕", listOf(InfoRow("字体", "Arial → NotoSansCJKsc-Regular"), InfoRow("", "微软雅黑 → NotoSansCJKsc-Regular"))),
                InfoSection("显示", listOf(InfoRow("刷新率", "已切换到 23.976 Hz"))),
            ),
            separator = "：",
        )
        assertEquals(
            """
            Koi 诊断报告
            条目：朝花夕誓

            [字幕]
            字体：Arial → NotoSansCJKsc-Regular
              微软雅黑 → NotoSansCJKsc-Regular

            [显示]
            刷新率：已切换到 23.976 Hz

            """.trimIndent(),
            report,
        )
    }
}
