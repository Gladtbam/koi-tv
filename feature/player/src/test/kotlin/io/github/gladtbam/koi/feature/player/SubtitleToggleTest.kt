package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.feature.player.SubtitleToggle.Shown
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleToggleTest {
    private val toggle = SubtitleToggle()

    private fun option(index: Int, language: String, title: String? = null, available: Boolean = true) =
        SubtitleOption(subtitleTrack(index, language).copy(title = title), available)

    private val options = listOf(option(7, "chi", "简日双语"), option(3, "chi", "繁体"), option(4, "eng"))

    @Test
    fun `关掉，再按恢复刚才的，第二条也一起`() {
        assertEquals(Shown(null), toggle.press(options, primary = 3, secondary = 4))
        assertEquals(Shown(3, 4), toggle.press(options, primary = null, secondary = null))
        // 恢复以后只剩一条了，再关再开也只有一条
        toggle.press(options, primary = 3, secondary = null)
        assertEquals(Shown(3), toggle.press(options, primary = null, secondary = null))
    }

    @Test
    fun `换了一集，轨道的序号和顺序不同时找最像的`() {
        toggle.press(options, primary = 3, secondary = 4)
        val next = listOf(option(2, "eng"), option(5, "chi", "简日双语"), option(6, "chi", "繁体"))
        assertEquals(Shown(6, 2), toggle.press(next, primary = null, secondary = null))
    }

    @Test
    fun `没用这个键关过时，显示能用的第一条`() {
        val broken = listOf(option(1, "jpn", available = false)) + options
        assertEquals(Shown(7), toggle.press(broken, primary = null, secondary = null))
        // 关掉的那条这一集没有，也是第一条
        toggle.press(listOf(option(9, "fre")), primary = 9, secondary = null)
        assertEquals(Shown(7), toggle.press(broken, primary = null, secondary = null))
        assertEquals(Shown(null), toggle.press(emptyList(), primary = null, secondary = null))
    }
}
