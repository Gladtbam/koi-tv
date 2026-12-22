package io.github.gladtbam.koi.feature.player

import androidx.compose.ui.unit.IntSize
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.player.engine.PictureCrop
import org.junit.Assert.assertEquals
import org.junit.Test

class PictureLayoutTest {

    private val screen = IntSize(1920, 1080)

    private fun layout(aspect: Float?, size: PictureSize) = PictureLayout.of(screen, aspect, size)

    @Test
    fun `原比例完整显示，三层一样大`() {
        val wide = layout(2.4f, PictureSize.ORIGINAL)
        assertEquals(IntSize(1920, 800), wide.picture)
        assertEquals(wide.picture, wide.visible)
        assertEquals(wide.picture, wide.fit)
        assertEquals(PictureCrop.NONE, wide.crop)
        assertEquals(IntSize(1440, 1080), layout(4f / 3, PictureSize.ORIGINAL).picture)
    }

    @Test
    fun `放大铺满时裁掉宽银幕的左右、老片的上下`() {
        val wide = layout(2.4f, PictureSize.FILL)
        assertEquals(IntSize(2592, 1080), wide.picture)
        assertEquals(screen, wide.visible)
        assertEquals(IntSize(1920, 800), wide.fit)
        assertEquals(PictureCrop(width = 1.35f, height = 1f), wide.crop)
        val old = layout(4f / 3, PictureSize.FILL)
        assertEquals(IntSize(1920, 1440), old.picture)
        assertEquals(PictureCrop(width = 1f, height = 4f / 3), old.crop)
    }

    @Test
    fun `放大 1_33 倍时 16 比 9 的画面四边都裁`() {
        val layout = layout(16f / 9, PictureSize.ZOOM)
        assertEquals(IntSize(2560, 1440), layout.picture)
        assertEquals(screen, layout.visible)
        assertEquals(screen, layout.fit)
    }

    @Test
    fun `放大后还没铺满时没铺满的方向不算裁掉`() {
        val layout = layout(2.88f, PictureSize.ZOOM)
        // 原比例是 1920×667，放大后高 889，上下仍有黑边
        assertEquals(IntSize(2560, 889), layout.picture)
        assertEquals(IntSize(1920, 889), layout.visible)
        assertEquals(1f, layout.crop.height)
    }

    @Test
    fun `拉伸时铺满屏幕，不裁`() {
        val layout = layout(4f / 3, PictureSize.STRETCH)
        assertEquals(screen, layout.picture)
        assertEquals(PictureCrop.NONE, layout.crop)
        assertEquals(IntSize(1440, 1080), layout.fit)
    }

    @Test
    fun `还不知道画面比例时先铺满`() {
        assertEquals(PictureLayout(screen, screen, screen), layout(null, PictureSize.FILL))
        assertEquals(PictureCrop.NONE, PictureLayout.of(IntSize.Zero, 2.4f, PictureSize.FILL).crop)
    }
}
