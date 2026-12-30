package io.github.gladtbam.koi.player.engine

import io.github.peerless2012.ass.Ass
import io.github.peerless2012.ass.AssTexType
import io.github.peerless2012.ass.AssVideoColorSpace
import org.junit.Assert.assertEquals
import org.junit.Test

/** 用 libass 真的画一块红色，看画出来是什么颜色。换算在 libass-android 里，升级它时靠这里发现规则变了。 */
class SubtitleColorsDeviceTest {

    /** 色彩标准写成 [matrix] 的字幕，在 [video] 的片子上纯红画成什么颜色。 */
    private fun red(matrix: String?, video: AssVideoColorSpace): String {
        val script = """
            [Script Info]
            ScriptType: v4.00+
            PlayResX: 640
            PlayResY: 360
            ${matrix?.let { "YCbCr Matrix: $it" }.orEmpty()}

            [V4+ Styles]
            Format: Name, Fontname, Fontsize, PrimaryColour, OutlineColour, BackColour, BorderStyle, Outline, Shadow
            Style: Default,Arial,20,&H000000FF,&H000000FF,&H000000FF,1,0,0

            [Events]
            Format: Layer, Start, End, Style, Text
            Dialogue: 0,0:00:00.00,0:00:10.00,Default,{\pos(320,180)\p1}m 0 0 l 100 0 100 100 0 100{\p0}
        """.trimIndent().toByteArray()
        val ass = Ass()
        try {
            val track = ass.createTrack().apply { readBuffer(script, 0, script.size) }
            val render = ass.createRender().apply {
                setTrack(track)
                setFrameSize(640, 360)
            }
            val space = SubtitleColors.videoSpace(video, SubtitleColors.subtitleSpace(script))
            val image = render.renderFrame(1_000, AssTexType.BITMAP_ALPHA, space)?.images?.single()
            return "%06X".format(checkNotNull(image).color ushr 8)
        } finally {
            ass.release()
        }
    }

    @Test
    fun hdSdrVideoGetsTheOldFilterColours() {
        assertEquals("FF1900", red("TV.601", AssVideoColorSpace.BT709_TV))
        assertEquals("FF1900", red(null, AssVideoColorSpace.BT709_TV))
        assertEquals("FF0000", red("TV.709", AssVideoColorSpace.BT709_TV))
        assertEquals("FF0000", red("None", AssVideoColorSpace.BT709_TV))
    }

    @Test
    fun otherVideoKeepsTheColours() {
        for (matrix in listOf(null, "TV.601", "TV.709", "None", "TV.2020")) {
            for (video in listOf(AssVideoColorSpace.BT2020_TV, AssVideoColorSpace.BT601_TV)) {
                assertEquals("$matrix $video", "FF0000", red(matrix, video))
            }
        }
    }
}
