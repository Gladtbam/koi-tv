package io.github.gladtbam.koi.image

import org.junit.Assert.assertEquals
import org.junit.Test

class ItemImageMapperTest {

    @Test
    fun `已有查询参数时把宽度接在后面`() {
        assertEquals(
            "http://nas:8096/Items/1/Images/Primary?tag=abc&quality=90&maxWidth=320",
            sizedImageUrl("http://nas:8096/Items/1/Images/Primary?tag=abc&quality=90", 320),
        )
    }

    @Test
    fun `没有查询参数时新开查询串`() {
        assertEquals("http://nas:8096/a.jpg?maxWidth=320", sizedImageUrl("http://nas:8096/a.jpg", 320))
    }

    @Test
    fun `差几个像素的宽度要同一张图，不会比显示的窄`() {
        assertEquals(listOf(256, 256, 288, 288), listOf(240, 256, 261, 262).map(::steppedWidth))
    }
}
