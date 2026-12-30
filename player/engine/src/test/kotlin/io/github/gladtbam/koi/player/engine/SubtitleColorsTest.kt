package io.github.gladtbam.koi.player.engine

import io.github.peerless2012.ass.AssVideoColorSpace.BT2020_TV
import io.github.peerless2012.ass.AssVideoColorSpace.BT601_PC
import io.github.peerless2012.ass.AssVideoColorSpace.BT601_TV
import io.github.peerless2012.ass.AssVideoColorSpace.BT709_PC
import io.github.peerless2012.ass.AssVideoColorSpace.BT709_TV
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleColorsTest {

    private fun spaceOf(matrix: String?, lineEnd: String = "\n") = SubtitleColors.subtitleSpace(
        listOfNotNull("[Script Info]", "Title: 某部剧", matrix?.let { "YCbCr Matrix: $it" }, "PlayResX: 1920", "")
            .joinToString(lineEnd).toByteArray(),
    )

    @Test
    fun `读出文件头写的标准，没写和认不出的当作标清`() {
        assertEquals(BT709_TV, spaceOf("TV.709"))
        assertEquals(BT709_TV, spaceOf("tv.709", lineEnd = "\r\n"))
        assertEquals(BT709_PC, spaceOf("PC.709"))
        assertEquals(BT601_PC, spaceOf("PC.601"))
        assertEquals(BT709_TV, spaceOf("TV.240M"))
        assertEquals(BT709_PC, spaceOf("PC.240M"))
        assertEquals(BT601_PC, spaceOf("PC.FCC"))
        assertEquals(BT601_TV, spaceOf("TV.601"))
        assertEquals(BT601_TV, spaceOf(null))
        assertEquals(BT601_TV, spaceOf("None"))
        assertEquals(BT601_TV, spaceOf("TV.2020"))
        assertEquals(BT601_TV, spaceOf(""))
    }

    @Test
    fun `只看这一条字幕的数据`() {
        val data = "YCbCr Matrix: TV.709\n[Script Info]\n".toByteArray()
        assertEquals(BT601_TV, SubtitleColors.subtitleSpace(data, offset = 21, length = data.size - 21))
        assertEquals(BT601_TV, SubtitleColors.subtitleSpace(ByteArray(0)))
    }

    @Test
    fun `片源是高清 SDR 时才换算`() {
        assertEquals(BT709_TV, SubtitleColors.videoSpace(BT709_TV, BT601_TV))
        assertEquals(BT709_TV, SubtitleColors.videoSpace(BT709_TV, null))
        // 告诉 libass-android 视频和字幕的一样，它就不换
        assertEquals(BT601_TV, SubtitleColors.videoSpace(BT2020_TV, BT601_TV))
        assertEquals(BT709_TV, SubtitleColors.videoSpace(BT2020_TV, BT709_TV))
        assertEquals(BT709_TV, SubtitleColors.videoSpace(BT601_TV, BT709_TV))
        assertEquals(BT601_TV, SubtitleColors.videoSpace(BT2020_TV, null))
    }
}
