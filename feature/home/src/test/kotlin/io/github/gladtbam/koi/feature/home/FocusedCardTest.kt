package io.github.gladtbam.koi.feature.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FocusedCardTest {

    private fun row(key: String, vararg ids: String) =
        HomeRow.Items(key, RowTitle.NextUp, CardStyle.THUMB, ids.map { item(it) })

    private val resume = row("resume", "a", "b", "c")
    private val latest = row("latest", "x", "y")

    @Test
    fun `卡片还在时不动焦点`() {
        assertNull(FocusedCard("resume", 0, "b", 1).replacementIn(listOf(row("resume", "b", "a", "c"), latest)))
    }

    @Test
    fun `卡片没了，焦点给顶上来的那张，最后一张没了给前一张`() {
        val rows = listOf(row("resume", "a", "c"), latest)
        assertEquals("resume" to "c", FocusedCard("resume", 0, "b", 1).replacementIn(rows))
        assertEquals("resume" to "b", FocusedCard("resume", 0, "c", 2).replacementIn(listOf(row("resume", "a", "b"), latest)))
    }

    @Test
    fun `整行没了，焦点给顶上来的那一行`() {
        assertEquals("latest" to "x", FocusedCard("resume", 0, "a", 0).replacementIn(listOf(latest)))
        assertEquals("resume" to "a", FocusedCard("latest", 1, "x", 0).replacementIn(listOf(resume)))
        assertNull(FocusedCard("latest", 1, "x", 0).replacementIn(emptyList()))
    }
}
