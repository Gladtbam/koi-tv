package io.github.gladtbam.koi.core.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleLogoTest {

    private val clear = 0x00FFFFFF
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF101010.toInt()

    /** 左边一半是字，右边透明。 */
    private fun logo(width: Int = 400, height: Int = 160, onLight: Boolean = false, text: (x: Int, y: Int) -> Int) =
        isLogoReadable(width, height, onLight) { x, y -> if (x < width / 2) text(x, y) else clear }

    @Test
    fun `亮色的字看得清，黑色的看不清`() {
        assertTrue(logo { _, _ -> white })
        assertTrue(logo { _, _ -> 0xFFE04040.toInt() })
        assertFalse(logo { _, _ -> black })
    }

    @Test
    fun `黑字带亮边看得清，只有零星亮点的看不清`() {
        assertTrue(logo { x, _ -> if (x % 50 < 15) white else black })
        assertFalse(logo { x, _ -> if (x % 50 < 5) white else black })
    }

    @Test
    fun `浅色主题里反过来，白字看不清，黑字看得清`() {
        assertFalse(logo(onLight = true) { _, _ -> white })
        assertTrue(logo(onLight = true) { _, _ -> black })
        assertTrue(logo(onLight = true) { _, _ -> 0xFFE04040.toInt() })
        // 白字带黑边
        assertTrue(logo(onLight = true) { x, _ -> if (x % 50 < 15) black else white })
    }

    @Test
    fun `又窄又高、整块不透明或全透明的不用`() {
        assertFalse(logo(width = 80, height = 160) { _, _ -> white })
        assertFalse(isLogoReadable(400, 160, onLight = false) { _, _ -> white })
        assertFalse(isLogoReadable(400, 160, onLight = false) { _, _ -> clear })
    }
}
