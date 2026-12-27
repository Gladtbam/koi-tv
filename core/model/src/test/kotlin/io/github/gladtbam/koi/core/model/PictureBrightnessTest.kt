package io.github.gladtbam.koi.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class PictureBrightnessTest {
    @Test
    fun `一档一档调暗，到底为止，不能比原来亮`() {
        assertEquals(90, PictureBrightness.stepped(100, -1))
        assertEquals(100, PictureBrightness.stepped(90, 1))
        assertEquals(100, PictureBrightness.stepped(100, 1))
        assertEquals(20, PictureBrightness.stepped(20, -1))
        assertEquals(20, PictureBrightness.stepped(100, -50))
    }

    @Test
    fun `导入的值不在范围里时改到边上`() {
        assertEquals(20, PictureBrightness.coerced(0))
        assertEquals(100, PictureBrightness.coerced(500))
        assertEquals(60, PictureBrightness.coerced(60))
    }
}
