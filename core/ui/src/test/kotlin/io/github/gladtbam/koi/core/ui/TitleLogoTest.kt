package io.github.gladtbam.koi.core.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleLogoTest {

    private val clear = 0x00FFFFFF
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF101010.toInt()

    /** 左边一半是字，右边透明。 */
    private fun logo(width: Int = 400, height: Int = 160, text: (x: Int, y: Int) -> Int) =
        isLogoReadable(width, height) { x, y -> if (x < width / 2) text(x, y) else clear }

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
    fun `又窄又高、整块不透明或全透明的不用`() {
        assertFalse(logo(width = 80, height = 160) { _, _ -> white })
        assertFalse(isLogoReadable(400, 160) { _, _ -> white })
        assertFalse(isLogoReadable(400, 160) { _, _ -> clear })
    }
}
