package io.github.gladtbam.koi.feature.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.gladtbam.koi.core.data.HomeRowView
import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.Genre
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** “加到首页”那一行的标题。 */
class HomeRowNameTest {

    @get:Rule
    val screen = KoiScreen()

    private val mystery = LibraryView(filter = BrowseFilter(genreIds = setOf("1")))
    private val names = mutableListOf<String>()
    private var state by mutableStateOf(LibraryUiState(view = mystery))
    private var button = HomeRowButton(adding = false) {}

    private fun show(opened: HomeRowView? = null) = screen.show {
        button = rememberToggleHomeRow(
            state,
            BrowseKind.MOVIES,
            title = "周末看",
            listName = "电影",
            opened = opened,
            onHome = false,
        ) { names += it }
    }

    private fun pressButton() {
        screen.compose.runOnUiThread { button.press() }
        screen.compose.waitForIdle()
    }

    @Test
    fun 类型的名字还没读到时_读到了再加() {
        show()
        pressButton()
        assertEquals(emptyList<String>(), names)
        assertTrue(button.adding)
        state = state.copy(filterOptions = FilterOptions(genres = listOf(Genre("1", "悬疑"))))
        screen.compose.waitForIdle()
        assertTrue("$names", names.single().startsWith("电影") && names.single().endsWith("悬疑"))
        assertFalse(button.adding)
    }

    @Test
    fun 从首页的一行打开_没改过用原来的标题_改过另外写() {
        state = state.copy(filterOptions = FilterOptions(genres = listOf(Genre("1", "悬疑"), Genre("2", "推理"))))
        show(opened = mystery.forHome)
        pressButton()
        assertEquals("周末看", names.single())
        state = state.copy(view = LibraryView(filter = BrowseFilter(genreIds = setOf("2"))))
        screen.compose.waitForIdle()
        pressButton()
        assertTrue("$names", names.last().startsWith("电影") && names.last().endsWith("推理"))
    }
}
