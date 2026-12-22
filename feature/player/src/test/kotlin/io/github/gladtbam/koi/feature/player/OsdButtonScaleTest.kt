package io.github.gladtbam.koi.feature.player

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OsdButtonScaleTest {

    @Test
    fun `标准大小时放得下，不缩小`() {
        // 电视宽 960dp，左右各留 48dp；按钮最多 14 个
        assertEquals(1f, osdButtonScale(864.dp, 14), 0f)
    }

    @Test
    fun `界面调到特大时刚好排满`() {
        val scale = osdButtonScale(672.dp, 14)
        assertTrue(scale in 0.75f..0.85f)
        // 14 个按钮、多出来的 8dp 和 14 个间隔
        assertEquals(672f, (48 * 14 + 8 + 12 * 14) * scale, 0.1f)
        // 按钮少的时候不用缩
        assertEquals(1f, osdButtonScale(672.dp, 10), 0f)
    }
}
