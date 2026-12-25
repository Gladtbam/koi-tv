package io.github.gladtbam.koi.feature.player

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OsdButtonScaleTest {

    @Test
    fun `按钮少时放得下，不缩小`() {
        // 电视宽 960dp，左右各留 48dp
        assertEquals(1f, osdButtonScale(864.dp, 14), 0f)
        assertEquals(1f, osdButtonScale(672.dp, 10), 0f)
    }

    @Test
    fun `按钮最多时刚好排满`() {
        // 能换集、能选画质、有章节时有 16 个：标准大小只缩一点，特大时也看得清、按得到
        listOf(864f to 0.85f..0.95f, 672f to 0.65f..0.75f).forEach { (width, range) ->
            val scale = osdButtonScale(width.dp, 16)
            assertTrue(scale in range)
            // 16 个按钮、多出来的 8dp 和 16 个间隔
            assertEquals(width, (48 * 16 + 8 + 12 * 16) * scale, 0.1f)
        }
    }
}
