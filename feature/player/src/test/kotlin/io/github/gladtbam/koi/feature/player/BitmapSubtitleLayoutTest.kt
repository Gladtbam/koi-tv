package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.feature.player.BitmapSubtitleLayout.Placement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BitmapSubtitleLayoutTest {

    private fun assertPlacement(expected: Placement, actual: Placement) {
        assertEquals(expected.left, actual.left, 1e-4f)
        assertEquals(expected.top, actual.top, 1e-4f)
        assertEquals(expected.width, actual.width, 1e-4f)
        assertEquals(expected.height, actual.height, 1e-4f)
    }

    @Test
    fun `由图片尺寸和比例算出画布尺寸`() {
        // PGS 的比例就是图片除以画布，反过来能还原画布
        val (width, height) = checkNotNull(BitmapSubtitleLayout.canvasSize(600, 90, 600f / 1920, 90f / 1080))

        assertEquals(1920f, width, 0.01f)
        assertEquals(1080f, height, 0.01f)
    }

    @Test
    fun `比例没设时算不出画布`() {
        assertNull(BitmapSubtitleLayout.canvasSize(600, 90, -Float.MAX_VALUE, 0.1f))
        assertNull(BitmapSubtitleLayout.canvasSize(600, 90, 0.3f, 0f))
        assertNull(BitmapSubtitleLayout.canvasSize(0, 90, 0.3f, 0.1f))
    }

    @Test
    fun `只有 16 比 9 的高清画布算完整画面`() {
        assertTrue(BitmapSubtitleLayout.isFullFrameCanvas(1920f, 1080f))
        assertTrue(BitmapSubtitleLayout.isFullFrameCanvas(1280f, 720f))
        assertTrue(BitmapSubtitleLayout.isFullFrameCanvas(3840f, 2160f))
        // 浮点误差
        assertTrue(BitmapSubtitleLayout.isFullFrameCanvas(1920.3f, 1079.8f))
        // DVD、标清 DVB 的像素不是方的
        assertFalse(BitmapSubtitleLayout.isFullFrameCanvas(720f, 480f))
        assertFalse(BitmapSubtitleLayout.isFullFrameCanvas(720f, 576f))
        // 按裁过的视频尺寸做的画布
        assertFalse(BitmapSubtitleLayout.isFullFrameCanvas(1920f, 800f))
        assertFalse(BitmapSubtitleLayout.isFullFrameCanvas(1440f, 1080f))
    }

    @Test
    fun `画布和屏幕形状相同时位置不变`() {
        val placement = Placement(left = 0.3f, top = 0.85f, width = 0.4f, height = 0.08f)

        assertPlacement(placement, BitmapSubtitleLayout.fit(placement, 1920f, 1080f, 1920f, 1080f))
        assertPlacement(placement, BitmapSubtitleLayout.fit(placement, 1920f, 1080f, 3840f, 2160f))
    }

    @Test
    fun `屏幕比画布窄时上下留边，字不变形`() {
        val placement = Placement(left = 0.25f, top = 0.9f, width = 0.5f, height = 0.1f)

        // 1920×1080 的画布缩到 1440×810，上下各留 135
        val fitted = BitmapSubtitleLayout.fit(placement, 1920f, 1080f, 1440f, 1080f)

        assertPlacement(
            Placement(left = 0.25f, top = (135f + 0.9f * 810) / 1080, width = 0.5f, height = 81f / 1080),
            fitted,
        )
        // 宽高比和原来一样：0.5×1440 比 81，等于 0.5×1920 比 108
        assertEquals(0.5f * 1920 / 108, fitted.width * 1440 / (fitted.height * 1080), 1e-3f)
    }

    @Test
    fun `屏幕比画布宽时左右留边`() {
        val placement = Placement(left = 0f, top = 0.5f, width = 1f, height = 0.1f)

        val fitted = BitmapSubtitleLayout.fit(placement, 1920f, 1080f, 2560f, 1080f)

        assertPlacement(Placement(left = 320f / 2560, top = 0.5f, width = 1920f / 2560, height = 0.1f), fitted)
    }
}
