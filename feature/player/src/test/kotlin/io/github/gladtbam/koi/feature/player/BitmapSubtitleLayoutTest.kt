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

    private fun bottom(placement: Placement) = placement.top + placement.height

    @Test
    fun `放大后居中的还居中，贴近哪边还贴近哪边，不出画面`() {
        val dialogue = Placement(left = 0.3f, top = 0.86f, width = 0.4f, height = 0.08f)
        val sign = Placement(left = 0.02f, top = 0.05f, width = 0.2f, height = 0.06f)

        val (larger, sideSign) = BitmapSubtitleLayout.resize(listOf(dialogue, sign), 1.5f)

        assertEquals(0.6f, larger.width, 1e-4f)
        assertEquals(0.12f, larger.height, 1e-4f)
        assertEquals(0.5f, larger.left + larger.width / 2, 1e-4f)
        // 底边几乎不动，往上长
        assertEquals(bottom(dialogue), bottom(larger), 0.01f)
        assertTrue(bottom(larger) <= 1f)
        assertEquals(0.3f, sideSign.width, 1e-4f)
        assertEquals(0.02f, sideSign.left, 0.01f)
        assertTrue(sideSign.top in 0f..0.05f)
    }

    @Test
    fun `缩小后也靠着原来的地方`() {
        val dialogue = Placement(left = 0.3f, top = 0.86f, width = 0.4f, height = 0.08f)
        val smaller = BitmapSubtitleLayout.resize(listOf(dialogue), 0.5f).single()

        assertEquals(0.2f, smaller.width, 1e-4f)
        assertEquals(0.5f, smaller.left + smaller.width / 2, 1e-4f)
        assertEquals(bottom(dialogue), bottom(smaller), 0.01f)
    }

    @Test
    fun `上下两行各一张图片时，放大后不叠在一起`() {
        val upper = Placement(left = 0.35f, top = 0.78f, width = 0.3f, height = 0.07f)
        val lower = Placement(left = 0.3f, top = 0.86f, width = 0.4f, height = 0.07f)

        val (first, second) = BitmapSubtitleLayout.resize(listOf(upper, lower), 1.5f)

        assertTrue(bottom(first) <= second.top)
        assertEquals(0.01f * 1.5f, second.top - bottom(first), 1e-4f)
        assertEquals(0.45f, first.width, 1e-4f)
        assertEquals(0.5f, first.left + first.width / 2, 1e-4f)
        assertTrue(bottom(second) <= 1f)
    }

    @Test
    fun `很宽的最多放到和画面一样宽，比例不变`() {
        val wide = Placement(left = 0.1f, top = 0.8f, width = 0.8f, height = 0.1f)
        val larger = BitmapSubtitleLayout.resize(listOf(wide), 1.5f).single()

        assertPlacement(Placement(left = 0f, top = larger.top, width = 1f, height = 0.125f), larger)
        // 整个画面那么大的一张动不了
        val full = Placement(left = 0f, top = 0f, width = 1f, height = 1f)
        assertPlacement(full, BitmapSubtitleLayout.resize(listOf(full), 1.5f).single())
    }

    @Test
    fun `原来就叠着的两张合在一起变，相对位置不变`() {
        val back = Placement(left = 0.3f, top = 0.8f, width = 0.4f, height = 0.1f)
        val front = Placement(left = 0.35f, top = 0.82f, width = 0.1f, height = 0.05f)

        val (larger, inside) = BitmapSubtitleLayout.resize(listOf(back, front), 1.25f)

        assertEquals(0.05f * 1.25f, inside.left - larger.left, 1e-4f)
        assertEquals(0.02f * 1.25f, inside.top - larger.top, 1e-4f)
    }
}
