package io.github.gladtbam.koi.ui

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.navigation.HomeKey
import io.github.gladtbam.koi.navigation.ItemDetailKey
import io.github.gladtbam.koi.navigation.LibraryKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryGoneTest {

    private val home = HomeKey("koi")
    private val deleted = LibraryKey("deleted", "没有了的", BrowseKind.MOVIES, topLevel = true)
    private val shows = LibraryKey("shows", "剧集", BrowseKind.TV_SHOWS, topLevel = true)
    private val pages = mutableStateListOf<NavKey>(home, deleted)
    private val answer = CompletableDeferred<Unit>()

    private fun TestScope.start() {
        backgroundScope.launch {
            leaveGoneLibraries(pages) { id ->
                answer.await()
                id == deleted.parentId
            }
        }
        settle()
    }

    private fun TestScope.settle() {
        Snapshot.sendApplyNotifications()
        runCurrent()
    }

    @Test
    fun `还停在没有了的媒体库上时回到首页`() = runTest {
        start()
        assertEquals(listOf(home, deleted), pages.toList())
        answer.complete(Unit)
        settle()
        assertEquals(listOf<NavKey>(home), pages.toList())
    }

    @Test
    fun `等的时候打开了别的页面就不动，回到那个媒体库时再看`() = runTest {
        start()
        pages += ItemDetailKey("film")
        settle()
        answer.complete(Unit)
        settle()
        assertEquals(listOf(home, deleted, ItemDetailKey("film")), pages.toList())
        pages.removeAt(pages.lastIndex)
        settle()
        assertEquals(listOf<NavKey>(home), pages.toList())
    }

    @Test
    fun `还在的媒体库、媒体库里的文件夹和合集不动`() = runTest {
        answer.complete(Unit)
        for (page in listOf(shows, deleted.copy(topLevel = false))) {
            pages[1] = page
            start()
            assertEquals(listOf(home, page), pages.toList())
        }
    }

    @Test
    fun `标题用服务器上现在的名字，读不到列表时用存下来的`() {
        val libraries = listOf(MediaLibrary("shows", "改过的名字", LibraryType.TV_SHOWS, image = null))
        assertEquals("改过的名字", libraries.nameOf(shows))
        assertEquals("剧集", emptyList<MediaLibrary>().nameOf(shows))
        assertEquals("剧集", libraries.nameOf(shows.copy(topLevel = false)))
    }
}
