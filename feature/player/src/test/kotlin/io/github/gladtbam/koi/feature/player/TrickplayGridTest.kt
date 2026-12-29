package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.TrickplayInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrickplayGridTest {

    // Jellyfin 默认：320 宽、10×10 一张拼图、10 秒一张
    private val info =
        TrickplayInfo(
            width = 320,
            height = 180,
            tileWidth = 10,
            tileHeight = 10,
            thumbnailCount = 143,
            intervalMillis = 10_000,
        )

    @Test
    fun `按位置取第几张缩略图`() {
        assertEquals(0, TrickplayGrid.thumbnailIndex(info, 0))
        assertEquals(0, TrickplayGrid.thumbnailIndex(info, 9_999))
        assertEquals(1, TrickplayGrid.thumbnailIndex(info, 10_000))
        // 超出范围的取最后一张或第一张
        assertEquals(142, TrickplayGrid.thumbnailIndex(info, 3_600_000))
        assertEquals(0, TrickplayGrid.thumbnailIndex(info, -5_000))
    }

    @Test
    fun `缩略图在拼图里按行排`() {
        assertEquals(TrickplayCell(tile = 0, x = 0, y = 0), TrickplayGrid.cell(info, 0))
        assertEquals(TrickplayCell(tile = 0, x = 320 * 3, y = 180 * 1), TrickplayGrid.cell(info, 13))
        assertEquals(TrickplayCell(tile = 0, x = 320 * 9, y = 180 * 9), TrickplayGrid.cell(info, 99))
        assertEquals(TrickplayCell(tile = 1, x = 320 * 2, y = 180 * 4), TrickplayGrid.cell(info, 142))
    }

    @Test
    fun `优先选不超过 480 宽的最大一种`() {
        val w320 = info
        val w480 = info.copy(width = 480, height = 270)
        val w640 = info.copy(width = 640, height = 360)
        assertEquals(w480, TrickplayGrid.choose(listOf(w320, w640, w480)))
        assertEquals(w640, TrickplayGrid.choose(listOf(w640, info.copy(width = 1280, height = 720))))
        assertNull(TrickplayGrid.choose(emptyList()))
    }
}
