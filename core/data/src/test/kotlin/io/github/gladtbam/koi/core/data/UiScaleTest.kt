package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.UiScale
import org.junit.Assert.assertEquals
import org.junit.Test

class UiScaleTest {

    @Test
    fun `按百分比调整屏幕密度`() {
        // 1080p 和 4K 电视常见的密度
        assertEquals(listOf(288, 320, 352, 400), UiScale.entries.map { scaledDensity(320, it) })
        assertEquals(listOf(576, 640, 704, 800), UiScale.entries.map { scaledDensity(640, it) })
        // 720p 的除不尽，四舍五入
        assertEquals(listOf(192, 213, 234, 266), UiScale.entries.map { scaledDensity(213, it) })
    }
}
