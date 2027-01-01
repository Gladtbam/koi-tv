package io.github.gladtbam.koi.ui

import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.FinishedTitle
import io.github.gladtbam.koi.core.data.HomeRowView
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import io.github.gladtbam.koi.navigation.AfterPlayKey
import io.github.gladtbam.koi.navigation.FacetsKey
import io.github.gladtbam.koi.navigation.HomeKey
import io.github.gladtbam.koi.navigation.ItemDetailKey
import io.github.gladtbam.koi.navigation.LibraryKey
import io.github.gladtbam.koi.navigation.LoginHeadersKey
import io.github.gladtbam.koi.navigation.PersonKey
import io.github.gladtbam.koi.navigation.PhoneLoginKey
import io.github.gladtbam.koi.navigation.SearchKey
import io.github.gladtbam.koi.navigation.ServerSelectKey
import io.github.gladtbam.koi.navigation.SettingsKey
import org.junit.Assert.assertEquals
import org.junit.Test

class KoiBackStackTest {

    private val home = HomeKey("koi")
    private val stack = mutableListOf<NavKey>(home)

    @Test
    fun `打开已经在返回栈里的页面时退回到那一页`() {
        stack.openItem("movie")
        stack.openPerson("actor")
        stack.openItem("other")
        stack.openPerson("actor")
        assertEquals(listOf(home, ItemDetailKey("movie"), PersonKey("actor")), stack)
    }

    @Test
    fun `放完一部又放完一部，“接着看什么”只留最后一页`() {
        stack.openItem("a")
        stack.openAfterPlay(FinishedTitle("koi", "a", "甲"))
        stack.openItem("b")
        stack.openAfterPlay(FinishedTitle("koi", "b", "乙"))
        assertEquals(listOf(home, ItemDetailKey("a"), ItemDetailKey("b"), AfterPlayKey("b", "乙")), stack)
    }

    @Test
    fun `添加完账号回到设置，登录的几页都不留`() {
        stack += SettingsKey
        stack += ServerSelectKey
        stack += LoginHeadersKey
        stack += PhoneLoginKey("http://192.168.1.10:8096")
        stack.leaveLogin()
        assertEquals(listOf(home, SettingsKey), stack)
    }

    @Test
    fun `从哪里打开搜索、媒体库和设置都先退回首页`() {
        stack.openItem("movie")
        stack.openTopLevel(SearchKey)
        assertEquals(listOf(home, SearchKey), stack)

        stack.openLibrary(MediaLibrary("lib", "电影", LibraryType.MOVIES, image = null))
        assertEquals(listOf(home, LibraryKey("lib", "电影", BrowseKind.MOVIES, topLevel = true)), stack)

        // 浏览不了的媒体库不打开
        stack.openLibrary(MediaLibrary("music", "音乐", LibraryType.MUSIC, image = null))
        assertEquals("lib", (stack.last() as LibraryKey).parentId)

        stack.openTopLevel(SettingsKey)
        stack.openTopLevel(null)
        assertEquals(listOf<NavKey>(home), stack)
    }

    @Test
    fun `从总览里选一类只列这个媒体库里的`() {
        val overview = FacetsKey("lib", "动画", BrowseKind.TV_SHOWS)
        val comedy = TitleFacet(TitleFacet.Kind.GENRE, "1", "喜剧")
        stack.openLibraryFacet(overview, comedy, "喜剧 · 动画")
        assertEquals(LibraryKey("lib", "喜剧 · 动画", BrowseKind.TV_SHOWS, facet = comedy), stack.last())
    }

    @Test
    fun `首页上自己加的行，没选筛选的打开后还叫行的名字，选了的另外带上那一页的名字`() {
        val mystery = TitleFacet(TitleFacet.Kind.GENRE, "1", "悬疑")
        stack.openRow(CustomHomeRow("lib", "周末看", BrowseKind.MOVIES, facet = mystery))
        assertEquals(LibraryKey("lib", "周末看", BrowseKind.MOVIES, facet = mystery), stack.last())

        val unwatched = HomeRowView(filter = BrowseFilter(played = PlayedFilter.UNPLAYED))
        stack.openRow(
            CustomHomeRow("lib", "周末看", BrowseKind.MOVIES, facet = mystery, view = unwatched, listName = "悬疑 · 电影"),
        )
        assertEquals("悬疑 · 电影", (stack.last() as LibraryKey).listName)
        stack.openRow(CustomHomeRow("lib", "周日看", BrowseKind.MOVIES, facet = mystery, view = unwatched))
        assertEquals("悬疑", (stack.last() as LibraryKey).listName)
    }

    @Test
    fun `从首页的一类点进影片，再点同一类，退回原来的列表`() {
        val mystery = TitleFacet(TitleFacet.Kind.GENRE, "1", "悬疑")
        stack.openRow(CustomHomeRow("", "悬疑", BrowseKind.ALL_TITLES, facet = mystery))
        stack.openItem("movie")
        stack.openFacet(mystery)
        assertEquals(2, stack.size)
    }

    @Test
    fun `合集进下一层列表，卡片样式跟着上一层，其他的打开详情`() {
        val folder = MediaItem(id = "c", type = MediaType.FOLDER, name = "合集")
        val from = LibraryKey("lib", "家庭视频", BrowseKind.FOLDER, landscape = true)
        stack.openLibraryItem(from, folder, inFolders = false)
        assertEquals(LibraryKey("c", "合集", BrowseKind.FOLDER, landscape = true), stack.last())
        val inFolders = LibraryKey("d", "动画", BrowseKind.FOLDER, landscape = true, inFolders = true)
        stack.openLibraryItem(from, folder.copy(id = "d", name = "动画"), inFolders = true)
        assertEquals(inFolders, stack.last())
        stack.openRow(CustomHomeRow("d", "动画", BrowseKind.FOLDER, landscape = true, inFolders = true))
        assertEquals(inFolders, stack.last())
        stack.openMediaItem(MediaItem(id = "m", type = MediaType.MOVIE, name = "电影"))
        assertEquals(ItemDetailKey("m"), stack.last())
    }

    @Test
    fun `设置里每一项都有自己的页面`() {
        val keys = SettingsDestination.entries.map { it.navKey() }
        assertEquals(keys.size, keys.toSet().size)
    }
}
