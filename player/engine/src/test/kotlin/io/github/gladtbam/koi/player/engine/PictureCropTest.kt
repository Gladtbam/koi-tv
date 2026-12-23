package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class PictureCropTest {

    @Test
    fun `没裁掉时边距是 0`() {
        assertEquals(PictureCrop.Margins(0, 0, 0), PictureCrop.NONE.margins(1920, 1080))
    }

    @Test
    fun `画面伸出画布的部分两边平分，按画布的大小换算`() {
        assertEquals(PictureCrop.Margins(-336, 0, 0), PictureCrop(width = 1.35f).margins(1920, 1080))
        // 降级后画布缩小一半，边距也减半
        assertEquals(PictureCrop.Margins(-168, 0, 0), PictureCrop(width = 1.35f).margins(960, 540))
        assertEquals(PictureCrop.Margins(0, -180, -180), PictureCrop(height = 4f / 3).margins(1920, 1080))
    }

    @Test
    fun `字幕画布伸进下方黑边时，只有下面有边距`() {
        // 1920x803 的画面，下面黑边高 138，画布高 941
        val crop = PictureCrop(bottomBar = 138f / 941)
        assertEquals(PictureCrop.Margins(0, 0, 138), crop.margins(1920, 941))
        assertEquals(PictureCrop.Margins(0, 0, 69), crop.margins(960, 471))
    }
}
