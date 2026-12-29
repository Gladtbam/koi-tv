package io.github.gladtbam.koi.feature.home

import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.PlayingElsewhere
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
    fun `右上角别的设备的卡片还在时不动焦点，没了给第一行`() {
        val phone = FocusedCard(HEADER_KEY, 0, "phone", 0)
        val elsewhere = listOf(ElsewhereItem(PlayingElsewhere("phone", "Pixel 9", "x", 0, canStop = true), item("x")))
        assertNull(phone.replacementIn(listOf(resume, latest), elsewhere))
        assertEquals("resume" to "a", phone.replacementIn(listOf(resume, latest), emptyList()))
    }

    @Test
    fun `卡片没了，焦点给顶上来的那张，最后一张没了给前一张`() {
        val rows = listOf(row("resume", "a", "c"), latest)
        assertEquals("resume" to "c", FocusedCard("resume", 0, "b", 1).replacementIn(rows))
        assertEquals(
            "resume" to "b",
            FocusedCard("resume", 0, "c", 2).replacementIn(listOf(row("resume", "a", "b"), latest)),
        )
    }

    @Test
    fun `焦点在“查看全部”上时，它还在就不动，没了给前一张`() {
        val more = resume.copy(more = CustomHomeRow("box", "合集", BrowseKind.FOLDER))
        val onMore = FocusedCard("resume", 0, MORE_KEY, 3)
        assertNull(onMore.replacementIn(listOf(more, latest)))
        assertEquals("resume" to "c", onMore.replacementIn(listOf(resume, latest)))
    }

    @Test
    fun `整行没了，焦点给顶上来的那一行`() {
        assertEquals("latest" to "x", FocusedCard("resume", 0, "a", 0).replacementIn(listOf(latest)))
        assertEquals("resume" to "a", FocusedCard("latest", 1, "x", 0).replacementIn(listOf(resume)))
        assertNull(FocusedCard("latest", 1, "x", 0).replacementIn(emptyList()))
    }
}
