package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.PlayedFilter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryViewRepositoryTest {

    private val unplayed = LibraryView(BrowseSort.RATING, BrowseFilter(played = PlayedFilter.UNPLAYED, year = 2023, tag = "治愈"))

    @Test
    fun `按账号和媒体库分别记，改回默认的不留`() {
        val stored = StoredLibraryViews()
            .with("a", "lib-1", unplayed)
            .with("a", "lib-2", LibraryView(BrowseSort.YEAR))
            .with("b", "lib-1", LibraryView(BrowseSort.DATE_ADDED))
        assertEquals(unplayed, stored.accounts.getValue("a")["lib-1"])
        assertEquals(BrowseSort.DATE_ADDED, stored.accounts.getValue("b")["lib-1"]?.sort)

        val reset = stored.with("a", "lib-1", LibraryView()).with("b", "lib-1", LibraryView())
        assertEquals(mapOf("a" to mapOf("lib-2" to LibraryView(BrowseSort.YEAR))), reset.accounts)
    }

    @Test
    fun `太多时去掉最早改的`() {
        val full = (1..StoredLibraryViews.LIMIT).fold(StoredLibraryViews()) { stored, n -> stored.with("a", "lib-$n", unplayed) }
        val views = full.with("a", "lib-1", LibraryView(BrowseSort.YEAR)).with("a", "new", unplayed).accounts.getValue("a")
        assertEquals(StoredLibraryViews.LIMIT, views.size)
        assertEquals(listOf("lib-3", "lib-1", "new"), views.keys.toList().let { listOf(it.first(), it[it.size - 2], it.last()) })
    }

    @Test
    fun `写进文件再读回来不变`() = runTest {
        val stored = StoredLibraryViews().with("a", "lib-1", unplayed)
        val bytes = ByteArrayOutputStream().also { StoredLibraryViewsSerializer.writeTo(stored, it) }.toByteArray()
        assertEquals(stored, StoredLibraryViewsSerializer.readFrom(ByteArrayInputStream(bytes)))
    }
}
