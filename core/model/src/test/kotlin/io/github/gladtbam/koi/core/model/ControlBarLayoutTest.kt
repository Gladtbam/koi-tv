package io.github.gladtbam.koi.core.model

import io.github.gladtbam.koi.core.model.ControlButton.AUDIO
import io.github.gladtbam.koi.core.model.ControlButton.INFO
import io.github.gladtbam.koi.core.model.ControlButton.SUBTITLES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlBarLayoutTest {

    @Test
    fun `没改过时按默认顺序全部放在控制栏上`() {
        val layout = ControlBarLayout()
        assertEquals(ControlButton.entries, layout.buttons)
        assertTrue(ControlButton.entries.all(layout::isOnBar))
    }

    @Test
    fun `收起来的按钮还在原来的位置，放回去不用重新排`() {
        val layout = ControlBarLayout().withMoved(INFO, 0).withOnBar(INFO, false)
        assertFalse(layout.isOnBar(INFO))
        assertEquals(INFO, layout.buttons.first())
        assertEquals(ControlButton.entries.size, layout.buttons.size)
        assertTrue(layout.withOnBar(INFO, true).isOnBar(INFO))
    }

    @Test
    fun `新一些的版本存的按钮不认识时跳过，再移动也不丢掉`() {
        val layout = ControlBarLayout(order = listOf("AUDIO", "NEWER", "SUBTITLES"), tucked = setOf("NEWER"))
        assertEquals(listOf(AUDIO, SUBTITLES), layout.buttons.take(2))
        val moved = layout.withMoved(INFO, 0)
        assertEquals(listOf("INFO", "AUDIO", "NEWER", "SUBTITLES"), moved.order.take(4))
        assertEquals(listOf(INFO, AUDIO, SUBTITLES), moved.buttons.take(3))
    }

    @Test
    fun `移到两头以外的按两头算`() {
        assertEquals(SUBTITLES, ControlBarLayout().withMoved(SUBTITLES, -1).buttons.first())
        assertEquals(SUBTITLES, ControlBarLayout().withMoved(SUBTITLES, 99).buttons.last())
    }
}
