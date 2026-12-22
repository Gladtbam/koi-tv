package io.github.gladtbam.koi.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackInfoFormatTest {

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
