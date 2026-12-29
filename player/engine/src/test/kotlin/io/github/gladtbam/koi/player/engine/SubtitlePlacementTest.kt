package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitlePlacementTest {

    /** 底部一行对白：从 [top] 到 [bottom]。 */
    private fun line(top: Float, bottom: Float, left: Float = 0.3f, right: Float = 0.7f) =
        SubtitleBox(left, top, right, bottom)

    private val primaryLine = line(0.85f, 0.92f)
    private val primary = SubtitleLayout(bottom = primaryLine)

    private fun assertNear(expected: Float, actual: Float) = assertEquals(expected, actual, 1e-4f)

    @Test
    fun `layout splits boxes at the middle of the frame`() {
        val sign = line(0.05f, 0.1f)
        val dialogue = line(0.85f, 0.92f)
        val second = line(0.78f, 0.84f, left = 0.2f, right = 0.5f)
        val layout = SubtitleLayout.of(listOf(sign, dialogue, second))
        assertEquals(sign, layout.top)
        assertEquals(SubtitleBox(0.2f, 0.78f, 0.7f, 0.92f), layout.bottom)
        assertNull(SubtitleLayout.of(emptyList()).top)
    }

    @Test
    fun `nothing moves without a second subtitle`() {
        assertEquals(
            SubtitleShifts.ZERO,
            SubtitlePlacement.shifts(primary, SubtitleLayout.EMPTY, SecondarySubtitlePosition.ABOVE),
        )
    }

    @Test
    fun `avoid keeps the second subtitle where it is when they do not overlap`() {
        val secondary = SubtitleLayout(bottom = line(0.6f, 0.66f))
        assertEquals(SubtitleShifts.ZERO, SubtitlePlacement.shifts(primary, secondary, SecondarySubtitlePosition.AVOID))
    }

    @Test
    fun `avoid moves an overlapping second subtitle just above the first`() {
        val secondary = SubtitleLayout(bottom = line(0.86f, 0.93f))
        val shifts = SubtitlePlacement.shifts(primary, secondary, SecondarySubtitlePosition.AVOID)
        // 第二条的底边挪到第一条顶边上方一个空隙
        assertNear(0.85f - SubtitlePlacement.GAP - 0.93f, shifts.secondaryBottom)
        assertNear(0f, shifts.primaryBottom)
    }

    @Test
    fun `above stacks the second subtitle on the first even without overlap`() {
        val secondary = SubtitleLayout(bottom = line(0.6f, 0.66f))
        val shifts = SubtitlePlacement.shifts(primary, secondary, SecondarySubtitlePosition.ABOVE)
        assertNear(0.85f - SubtitlePlacement.GAP - 0.66f, shifts.secondaryBottom)
    }

    @Test
    fun `below keeps the second subtitle at the bottom and lifts the first above it`() {
        val secondary = SubtitleLayout(bottom = line(0.86f, 0.93f))
        val shifts = SubtitlePlacement.shifts(primary, secondary, SecondarySubtitlePosition.BELOW)
        // 两条里更低的底边是 0.93，第二条不动
        assertNear(0f, shifts.secondaryBottom)
        // 第一条的底边挪到第二条顶边上方
        assertNear(0.86f - SubtitlePlacement.GAP - 0.92f, shifts.primaryBottom)
    }

    @Test
    fun `below moves a higher second subtitle down to the bottom line`() {
        val secondary = SubtitleLayout(bottom = line(0.6f, 0.66f))
        val shifts = SubtitlePlacement.shifts(primary, secondary, SecondarySubtitlePosition.BELOW)
        assertNear(0.92f - 0.66f, shifts.secondaryBottom)
        val secondaryTop = 0.6f + shifts.secondaryBottom
        assertNear(secondaryTop - SubtitlePlacement.GAP - 0.92f, shifts.primaryBottom)
    }

    @Test
    fun `top moves the second subtitle's dialogue to the top margin`() {
        val secondary = SubtitleLayout(bottom = line(0.86f, 0.93f))
        val shifts = SubtitlePlacement.shifts(primary, secondary, SecondarySubtitlePosition.TOP)
        assertNear(SubtitlePlacement.TOP_MARGIN - 0.86f, shifts.secondaryBottom)
    }

    @Test
    fun `top goes below the first subtitle's signs at the top`() {
        val withSign = SubtitleLayout(top = line(0.03f, 0.1f), bottom = primaryLine)
        val secondary = SubtitleLayout(bottom = line(0.86f, 0.93f))
        val shifts = SubtitlePlacement.shifts(withSign, secondary, SecondarySubtitlePosition.TOP)
        assertNear(0.1f + SubtitlePlacement.GAP - 0.86f, shifts.secondaryBottom)
    }

    @Test
    fun `overlapping top halves move the second one below the first`() {
        val withSign = SubtitleLayout(top = line(0.03f, 0.1f), bottom = primaryLine)
        val secondary = SubtitleLayout(top = line(0.05f, 0.12f))
        val shifts = SubtitlePlacement.shifts(withSign, secondary, SecondarySubtitlePosition.ABOVE)
        assertNear(0.1f + SubtitlePlacement.GAP - 0.05f, shifts.secondaryTop)
        assertNear(0f, shifts.secondaryBottom)
    }

    @Test
    fun `second subtitle alone stays where it is`() {
        val secondary = SubtitleLayout(bottom = line(0.86f, 0.93f))
        for (position in listOf(
            SecondarySubtitlePosition.AVOID,
            SecondarySubtitlePosition.ABOVE,
            SecondarySubtitlePosition.BELOW,
        )) {
            assertEquals(
                position.name,
                SubtitleShifts.ZERO,
                SubtitlePlacement.shifts(SubtitleLayout.EMPTY, secondary, position),
            )
        }
    }

    @Test
    fun `without a limit nothing moves for one subtitle`() {
        assertEquals(
            SubtitleShifts.ZERO,
            SubtitlePlacement.shifts(primary, SubtitleLayout.EMPTY, SecondarySubtitlePosition.AVOID),
        )
    }

    @Test
    fun `open controls lift the bottom dialogue just above them`() {
        val shifts =
            SubtitlePlacement.shifts(primary, SubtitleLayout.EMPTY, SecondarySubtitlePosition.AVOID, bottomLimit = 0.8f)
        assertNear(0.8f - SubtitlePlacement.GAP - 0.92f, shifts.primaryBottom)
        assertNear(0f, shifts.primaryTop)
    }

    @Test
    fun `signs at the top stay put while the dialogue moves up`() {
        val withSign = SubtitleLayout(top = line(0.03f, 0.1f), bottom = primaryLine)
        val shifts =
            SubtitlePlacement.shifts(
                withSign,
                SubtitleLayout.EMPTY,
                SecondarySubtitlePosition.AVOID,
                bottomLimit = 0.8f,
            )
        assertNear(0f, shifts.primaryTop)
        assertTrue(shifts.primaryBottom < 0f)
    }

    @Test
    fun `dialogue already above the controls does not move`() {
        val high = SubtitleLayout(bottom = line(0.6f, 0.7f))
        assertEquals(
            SubtitleShifts.ZERO,
            SubtitlePlacement.shifts(high, SubtitleLayout.EMPTY, SecondarySubtitlePosition.AVOID, bottomLimit = 0.8f),
        )
    }

    @Test
    fun `stacked subtitles move up together`() {
        val secondary = SubtitleLayout(bottom = line(0.86f, 0.93f))
        val plain = SubtitlePlacement.shifts(primary, secondary, SecondarySubtitlePosition.BELOW)
        val lifted = SubtitlePlacement.shifts(primary, secondary, SecondarySubtitlePosition.BELOW, bottomLimit = 0.8f)
        // 第二条在最下面，它的底边贴着控制栏上方；两条之间的距离不变
        assertNear(0.8f - SubtitlePlacement.GAP, 0.93f + lifted.secondaryBottom)
        assertNear(plain.primaryBottom - plain.secondaryBottom, lifted.primaryBottom - lifted.secondaryBottom)
    }

    @Test
    fun `a second subtitle moved to the top stays at the top`() {
        val secondary = SubtitleLayout(bottom = line(0.86f, 0.93f))
        val plain = SubtitlePlacement.shifts(primary, secondary, SecondarySubtitlePosition.TOP)
        val lifted = SubtitlePlacement.shifts(primary, secondary, SecondarySubtitlePosition.TOP, bottomLimit = 0.8f)
        assertNear(plain.secondaryBottom, lifted.secondaryBottom)
        assertNear(0.8f - SubtitlePlacement.GAP - 0.92f, lifted.primaryBottom)
    }

    @Test
    fun `a second subtitle alone also moves above the controls`() {
        val secondary = SubtitleLayout(bottom = line(0.86f, 0.93f))
        val shifts =
            SubtitlePlacement.shifts(
                SubtitleLayout.EMPTY,
                secondary,
                SecondarySubtitlePosition.AVOID,
                bottomLimit = 0.8f,
            )
        assertNear(0.8f - SubtitlePlacement.GAP - 0.93f, shifts.secondaryBottom)
    }
}
