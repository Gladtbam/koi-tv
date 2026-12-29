package io.github.gladtbam.koi.feature.player

import androidx.compose.ui.unit.IntSize
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.player.engine.PictureCrop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun `对白放进黑边时，字幕层从画面上边伸到屏幕底边`() {
        val layout = PictureLayout.of(IntSize(1920, 1080), 2.39f, PictureSize.ORIGINAL, useBottomBar = true)
        assertEquals(IntSize(1920, 803), layout.picture)
        // 画面从 138 到 941，下面的黑边高 139
        assertEquals(139, layout.bottomBar)
        assertEquals(IntSize(1920, 942), layout.libassLayer)
        assertEquals(IntSize(1920, 942), layout.cueLayer)
        assertEquals(PictureCrop(bottomBar = 139f / 942), layout.crop)
        assertEquals(803f / 942, layout.cueScale, 1e-4f)
    }

    @Test
    fun `左右有黑边、没有黑边或者黑边太窄时，字幕层不变`() {
        for (aspect in listOf(4f / 3, 16f / 9, 1920f / 1040)) {
            val layout = PictureLayout.of(IntSize(1920, 1080), aspect, PictureSize.ORIGINAL, useBottomBar = true)
            assertEquals(PictureLayout.of(IntSize(1920, 1080), aspect, PictureSize.ORIGINAL), layout)
            assertEquals(1f, layout.cueScale, 0f)
        }
        // 2:1 的黑边高 60，放得下一行
        assertEquals(60, PictureLayout.of(IntSize(1920, 1080), 2f, PictureSize.ORIGINAL, useBottomBar = true).bottomBar)
        // 放大铺满后黑边没了
        assertEquals(0, PictureLayout.of(IntSize(1920, 1080), 2.39f, PictureSize.FILL, useBottomBar = true).bottomBar)
    }

    @Test
    fun `放大后还剩一点黑边时，两种字幕的层底边都在屏幕底边`() {
        val screen = IntSize(1920, 1080)
        val layout = PictureLayout.of(screen, 2.76f, PictureSize.ZOOM, useBottomBar = true)
        assertTrue(layout.bottomBar > 0)
        assertTrue(layout.crop.width > 1f)
        assertEquals(1f, layout.crop.height, 0f)
        assertEquals(1080, centeredTop(1080, layout.visible.height) + layout.libassLayer.height)
        assertEquals(1080f, (centeredTop(1080, layout.fit.height) + layout.cueLayer.height).toFloat(), 1f)
    }

    private fun trimmed(aspect: Float, size: PictureSize, bars: BlackBars, useBottomBar: Boolean = false) =
        PictureLayout.of(screen, aspect, size, useBottomBar, bars)

    @Test
    fun `做进画面里的上下黑边，铺满时裁掉它和左右`() {
        // 1920×1080 里的 2.4:1，内容高 800
        val bars = BlackBars(vertical = 140f / 1080)
        val filled = trimmed(16f / 9, PictureSize.FILL, bars)
        assertEquals(IntSize(2592, 1458), filled.picture)
        assertEquals(screen, filled.visible)
        // 去掉黑边、画面完整显示：左右已经到头了，没有变化
        assertEquals(screen, trimmed(16f / 9, PictureSize.TRIM, bars).picture)
        assertEquals(screen, trimmed(16f / 9, PictureSize.ORIGINAL, bars).picture)
    }

    @Test
    fun `做进画面里的左右黑边，去掉以后和 4 比 3 的一样`() {
        val bars = BlackBars(side = 240f / 1920)
        assertEquals(screen, trimmed(16f / 9, PictureSize.TRIM, bars).picture)
        assertEquals(IntSize(2560, 1440), trimmed(16f / 9, PictureSize.FILL, bars).picture)
    }

    @Test
    fun `四边都有黑边时去掉黑边，画面放大到顶着屏幕`() {
        // 4:3 里的 16:9，原比例时四边都黑
        val bars = BlackBars(vertical = 0.125f)
        val layout = trimmed(4f / 3, PictureSize.TRIM, bars)
        assertEquals(IntSize(1920, 1440), layout.picture)
        assertEquals(screen, layout.visible)
        assertEquals(IntSize(1440, 1080), layout.fit)
    }

    @Test
    fun `黑边做进了画面里时，对白贴着底边放，不用把字幕层加高`() {
        val bars = BlackBars(vertical = 140f / 1080)
        val layout = trimmed(16f / 9, PictureSize.ORIGINAL, bars, useBottomBar = true)
        assertTrue(layout.barInPicture)
        assertEquals(0, layout.bottomBar)
        assertEquals(PictureCrop.NONE, layout.crop)
        // 没打开、黑边太窄、铺满以后没有黑边时都不动
        assertFalse(trimmed(16f / 9, PictureSize.ORIGINAL, bars).barInPicture)
        assertFalse(
            trimmed(16f / 9, PictureSize.ORIGINAL, BlackBars(vertical = 0.03f), useBottomBar = true).barInPicture,
        )
        assertFalse(trimmed(16f / 9, PictureSize.FILL, bars, useBottomBar = true).barInPicture)
        // 画面外面本来就有黑边的，照原来的做法
        assertFalse(trimmed(2.4f, PictureSize.ORIGINAL, BlackBars.NONE, useBottomBar = true).barInPicture)
    }
}
