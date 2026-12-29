package io.github.gladtbam.koi.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeepFocusedInPlaceTest {

    /** 屏幕上从第 [first] 项开始是 [keys]，每项宽 100，第一项滚出去了 [scrolled]。 */
    private fun shown(vararg keys: String, first: Int = 0, scrolled: Int = 0) =
        keys.mapIndexed { index, key -> ShownItem(key, first + index, index * 100 - scrolled) }

    @Test
    fun `焦点前面多了一项，焦点那一项留在原来的位置`() {
        assertEquals(
            KeepScroll(2, -100),
            scrollToKeep(shown("a", "b", "c"), atStart = true, listOf("a", "new", "b", "c"), focusedKey = "b"),
        )
    }

    @Test
    fun `屏幕上的第一项被移到最前面，列表不跟着它走`() {
        val shown = shown("c", "d", "e", first = 2, scrolled = 30)

        assertEquals(
            KeepScroll(3, -70),
            scrollToKeep(shown, atStart = false, listOf("c", "a", "b", "d", "e"), focusedKey = "d"),
        )
    }

    @Test
    fun `焦点那一项自己移到最前面，滚到它那里`() {
        assertEquals(
            KeepScroll(0, -100),
            scrollToKeep(shown("c", "d", first = 2), atStart = false, listOf("d", "a", "b", "c"), focusedKey = "d"),
        )
    }

    @Test
    fun `从屏幕上的第一项到焦点都没变时交给 Compose`() {
        val shown = shown("c", "d", "e", first = 2)

        assertNull(scrollToKeep(shown, atStart = false, listOf("new", "a", "b", "c", "d", "e"), focusedKey = "d"))
        assertNull(scrollToKeep(shown, atStart = false, listOf("a", "b", "c", "d", "new"), focusedKey = "d"))
    }

    @Test
    fun `焦点不在这里、又停在最前面时，新加在前面的看得到`() {
        val keys = listOf("new", "a", "b")

        assertEquals(KeepScroll(0, 0), scrollToKeep(shown("a", "b"), atStart = true, keys, focusedKey = null))
        assertNull(scrollToKeep(shown("b", first = 1), atStart = false, keys, focusedKey = null))
        assertNull(scrollToKeep(shown("a", "b"), atStart = true, listOf("a", "new", "b"), focusedKey = null))
    }

    @Test
    fun `焦点那一项没了，或者列表还没排出来时不管`() {
        assertNull(scrollToKeep(shown("a", "b"), atStart = false, listOf("a", "c"), focusedKey = "b"))
        assertNull(scrollToKeep(emptyList(), atStart = true, listOf("a"), focusedKey = "a"))
        assertNull(scrollToKeep(shown("a"), atStart = true, emptyList(), focusedKey = null))
    }

    @Test
    fun `网格前面多出不满一行时，按焦点那一项的行来滚`() {
        // 一行三张，焦点在第二行最后一张，前面多了一张后它换到第三行
        val shown = ('d'..'i').mapIndexed { index, key -> ShownItem("$key", index + 3, index / 3 * 100) }
        val grown = listOf("new") + ('a'..'i').map { "$it" }

        assertEquals(KeepScroll(6, 0), scrollToKeep(shown, atStart = false, grown, focusedKey = "f", perLine = 3))
        assertNull(
            scrollToKeep(
                shown,
                atStart = false,
                listOf("x", "y", "z") + ('a'..'i').map { "$it" },
                focusedKey = "f",
                perLine = 3,
            ),
        )
    }
}
