package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class PictureCropTest {

    @Test
    fun `没裁掉时边距是 0`() {
        assertEquals(PictureCrop.Margins(0, 0), PictureCrop.NONE.margins(1920, 1080))
    }

    @Test
    fun `画面伸出画布的部分两边平分，按画布的大小换算`() {
        assertEquals(PictureCrop.Margins(-336, 0), PictureCrop(width = 1.35f).margins(1920, 1080))
        // 降级后画布缩小一半，边距也减半
        assertEquals(PictureCrop.Margins(-168, 0), PictureCrop(width = 1.35f).margins(960, 540))
        assertEquals(PictureCrop.Margins(0, -180), PictureCrop(height = 4f / 3).margins(1920, 1080))
    }
}
