package io.github.gladtbam.koi.feature.library

import android.os.SystemClock
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeStyle
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.WatchedItem
import io.github.gladtbam.koi.core.uitest.KoiScreen
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 媒体库和观看历史还在读取、读取失败时的焦点：等着的在第一项上，移到左侧导航上的不抢过来。 */
class PageLoadingFocusTest {

    @get:Rule
    val screen = KoiScreen()

    private val films = LibraryContent.Items(
        List(30) { MediaItem(id = "$it", type = MediaType.MOVIE, name = "第 $it 部") },
        totalCount = 30,
        nextIndex = 30,
    )
    private val history = WatchHistoryUiState.Loaded(
        today = LocalDate.of(2026, 1, 2),
        days = listOf(
            WatchedDay(
                LocalDate.of(2026, 1, 1),
                List(3) {
                    WatchedItem(
                        MediaItem(id = "h$it", type = MediaType.MOVIE, name = "看过 $it"),
                        Instant.parse("2026-01-01T12:00:00Z"),
                    )
                },
            ),
        ),
    )

    private var library by mutableStateOf(LibraryUiState(content = LibraryContent.Loading))
    private var watched by mutableStateOf<WatchHistoryUiState>(WatchHistoryUiState.Loading)
    private val sidebar = FocusRequester()
    private var sidebarFocused = 0

    /** 按了重试，页面开始重新读。 */
    private val actions = LibraryActions(
        onItemClick = {},
        onItemMenu = {},
        onOpenUpcoming = {},
        onSearch = null,
        onOpenFacets = {},
        onToggleHomeRow = {},
        onSelectSort = {},
        onSelectLayout = {},
        onSelectFolders = {},
        onChangeFilter = {},
        onLoadFilterOptions = {},
        onRetry = { library = library.copy(content = LibraryContent.Loading) },
        onLoadMore = {},
        onRetryLoadMore = {},
        onLoadEarlier = {},
        onRetryLoadEarlier = {},
        onJump = {},
        onJumpFocused = {},
        onColumns = {},
    )

    private fun showWithSidebar(page: @Composable () -> Unit) = screen.show {
        Row {
            Box(
                Modifier.size(80.dp).focusRequester(sidebar).onFocusChanged { if (it.isFocused) sidebarFocused++ }
                    .focusable().semantics { contentDescription = "侧栏" },
            )
            page()
        }
    }

    private fun showLibrary() = showWithSidebar {
        LibraryScreenContent(library, BrowseKind.MOVIES, "电影", landscape = false, actions = actions)
    }

    private fun showHistory() = showWithSidebar {
        WatchHistoryContent(
            uiState = watched,
            onRetry = { watched = WatchHistoryUiState.Loading },
            onLoadMore = {},
            onRetryLoadMore = {},
            onOpenItem = {},
            onItemMenu = {},
        )
    }

    private fun change(block: () -> Unit) {
        screen.compose.runOnUiThread(block)
        screen.compose.waitForIdle()
    }

    /** 被拉回去要等几帧。 */
    private fun assertStaysInSidebar() {
        SystemClock.sleep(300)
        screen.compose.waitForIdle()
        screen.assertFocused("侧栏")
    }

    @Test
    fun 媒体库还在读时移到侧栏_读到了和读取失败都不抢焦点() {
        showLibrary()
        change { sidebar.requestFocus() }
        change { library = library.copy(content = films) }
        assertStaysInSidebar()
        change { library = library.copy(content = LibraryContent.Loading) }
        change { library = library.copy(content = LibraryContent.Error(ServerError.UNREACHABLE)) }
        assertStaysInSidebar()
    }

    @Test
    fun 媒体库一直等着的_读到了在第一部上_侧栏不闪一下() {
        showLibrary()
        screen.assertFocused(LOADING)
        val before = sidebarFocused
        change { library = library.copy(content = films) }
        screen.assertFocused("第 0 部")
        assertEquals("焦点不能先跳到侧栏再回来，侧栏会展开一下", before, sidebarFocused)
    }

    @Test
    fun 媒体库读取失败_重试后到第一部_不停在标题栏的按钮上() {
        showLibrary()
        change { library = library.copy(content = LibraryContent.Error(ServerError.UNREACHABLE)) }
        screen.assertFocused(RETRY)
        screen.press(KEYCODE_DPAD_CENTER)
        screen.assertFocused(LOADING)
        change { library = library.copy(content = films) }
        screen.assertFocused("第 0 部")
    }

    @Test
    fun 文件夹开头全是打不开的_读到能打开的以后焦点在第一部上() {
        val photos = LibraryContent.Items(emptyList(), totalCount = 90, nextIndex = 60)
        showLibrary()
        for (content in listOf(photos, photos.copy(loadingMore = true))) {
            change { library = library.copy(content = content) }
            screen.assertFocused(LOADING)
        }
        change { library = library.copy(content = films) }
        screen.assertFocused("第 0 部")
    }

    @Test
    fun 全是打不开的_接着读失败了_能移到重试上() {
        showLibrary()
        change {
            library = library.copy(
                content = LibraryContent.Items(emptyList(), totalCount = 90, nextIndex = 60, loadMoreFailed = true),
            )
        }
        assertFalse("焦点停在看不见的地方", screen.hasFocus(LOADING))
        if (screen.hasFocus("侧栏")) screen.press(KEYCODE_DPAD_RIGHT)
        if (!screen.hasFocus(RETRY)) screen.press(KEYCODE_DPAD_DOWN)
        screen.assertFocused(RETRY)
    }

    @Test
    fun 筛不出内容时打开筛选又关上_焦点在清除筛选上() {
        library = library.copy(view = LibraryView(filter = BrowseFilter(played = PlayedFilter.UNPLAYED)))
        showLibrary()
        change { sidebar.requestFocus() }
        change { library = library.copy(content = LibraryContent.Empty) }
        assertStaysInSidebar()
        screen.tap(UNPLAYED)
        screen.press(KEYCODE_BACK)
        screen.assertFocused(CLEAR)
    }

    @Test
    fun 关过筛选又移到侧栏_换主题时不抢焦点() {
        library = library.copy(content = films)
        showLibrary()
        screen.tap(FILTER)
        screen.press(KEYCODE_BACK)
        screen.assertFocused(FILTER)
        change { sidebar.requestFocus() }
        change { screen.theme = KoiThemeStyle.SKY }
        SystemClock.sleep(300)
        screen.compose.waitForIdle()
        assertFalse("媒体库把焦点拿走了", screen.hasFocus(FILTER) || screen.hasFocus("第"))
    }

    @Test
    fun 出错时开着筛选_自己重试时关上_焦点在页面上() {
        showLibrary()
        change { library = library.copy(content = LibraryContent.Error(ServerError.UNREACHABLE)) }
        screen.tap(FILTER)
        change { library = library.copy(content = LibraryContent.Loading) }
        screen.press(KEYCODE_BACK)
        screen.assertFocused(FILTER)
    }

    @Test
    fun 换了排序重新读_焦点留在标题栏的按钮上() {
        library = library.copy(content = films)
        showLibrary()
        screen.assertFocused("第 0 部")
        screen.press(KEYCODE_DPAD_UP)
        assertTrue("焦点没到标题栏上", !screen.hasFocus("第") && !screen.hasFocus("侧栏"))
        val before = sidebarFocused
        change {
            library = library.copy(view = LibraryView(sort = BrowseSort.YEAR), content = LibraryContent.Loading)
        }
        SystemClock.sleep(300)
        screen.compose.waitForIdle()
        assertTrue("还在读的时候把焦点拿走了", !screen.hasFocus(LOADING))
        change { library = library.copy(content = films) }
        assertTrue("焦点没留在标题栏上", !screen.hasFocus("第") && !screen.hasFocus("侧栏"))
        assertEquals(before, sidebarFocused)
    }

    @Test
    fun 观看历史还在读时移到侧栏_读到了不抢焦点() {
        showHistory()
        change { sidebar.requestFocus() }
        change { watched = history }
        assertStaysInSidebar()
    }

    @Test
    fun 观看历史是空的_焦点在侧栏上时有了内容也不抢() {
        showHistory()
        change { watched = history.copy(days = emptyList()) }
        change { sidebar.requestFocus() }
        change { watched = history }
        assertStaysInSidebar()
    }

    @Test
    fun 观看历史一直等着的_失败在重试上_读到了在第一项上() {
        showHistory()
        screen.assertFocused(LOADING)
        change { watched = WatchHistoryUiState.Error(ServerError.UNREACHABLE) }
        screen.assertFocused(RETRY)
        screen.press(KEYCODE_DPAD_CENTER)
        screen.assertFocused(LOADING)
        change { watched = history }
        screen.assertFocused("看过 0")
    }

    private companion object {
        const val LOADING = "Loading"
        const val RETRY = "Retry"
        const val FILTER = "Filter"
        const val UNPLAYED = "Unwatched"
        const val CLEAR = "Clear filters"
    }
}
