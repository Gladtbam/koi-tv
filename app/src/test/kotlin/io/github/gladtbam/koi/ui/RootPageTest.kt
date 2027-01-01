package io.github.gladtbam.koi.ui

import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.navigation.AccountChooserKey
import io.github.gladtbam.koi.navigation.HomeKey
import io.github.gladtbam.koi.navigation.ItemDetailKey
import io.github.gladtbam.koi.navigation.LibraryKey
import io.github.gladtbam.koi.navigation.SearchKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RootPageTest {

    private val film = MediaItem(id = "m1", type = MediaType.MOVIE, name = "电影")
    private val startPage = LibraryKey("lib", "动画", BrowseKind.TV_SHOWS, topLevel = true)

    @Test
    fun `换了起点，原来的页面都不留，打开选好的媒体库`() {
        val stack = mutableListOf<NavKey>(HomeKey("a"), SearchKey, ItemDetailKey("x"))
        stack.startOver(HomeKey("b"), item = null, startPage)
        assertEquals(listOf(HomeKey("b"), startPage), stack)

        stack.startOver(AccountChooserKey, item = null, startPage = null)
        assertEquals(listOf<NavKey>(AccountChooserKey), stack)
    }

    @Test
    fun `为了打开另一个账号里的一项才换的，打开它，不进选好的媒体库`() {
        val stack = mutableListOf<NavKey>(HomeKey("a"), SearchKey)
        stack.startOver(HomeKey("b"), film, startPage)
        assertEquals(listOf(HomeKey("b"), ItemDetailKey("m1")), stack)
    }

    @Test
    fun `等着打开的一项只用一次，换到了别的起点就作废`() {
        val waiting = OtherAccountItem()
        waiting.open("b", film)
        assertEquals(film, waiting.take(HomeKey("b")))
        assertNull(waiting.take(HomeKey("b")))

        waiting.open("b", film)
        assertNull(waiting.take(HomeKey("c")))
        assertNull("作废以后再换到那个账号也不打开", waiting.take(HomeKey("b")))
    }
}
