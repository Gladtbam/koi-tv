package io.github.gladtbam.koi.feature.library

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 按年份排序时右边的年份，和合集标题下面的简介。 */
class YearJumpTest {

    @get:Rule
    val screen = KoiScreen()

    /** 一年 6 部，40 年，一屏放不下这么多年份。 */
    private val shows = (2026 downTo 1987).flatMap { year ->
        (1..6).map { MediaItem("$year-$it", MediaType.SERIES, "$year 年第 $it 部", productionYear = year) }
    }
    private val index = JumpIndex(
        JumpTarget("2026-1", 0),
        shows.withIndex().groupBy({ "${it.value.productionYear}" }, { JumpTarget(it.value.id, it.index) })
            .mapValues { it.value.first() },
        shows.associate { it.id to "${it.productionYear}" },
    )
    private var uiState by mutableStateOf(
        LibraryUiState(
            LibraryView(BrowseSort.YEAR),
            jumpIndex = index,
            content = LibraryContent.Items(shows, totalCount = shows.size, nextIndex = shows.size),
        ),
    )
    private val jumped = mutableListOf<String>()

    private fun show(overview: String? = null) = screen.show {
        LibraryScreenContent(
            uiState = uiState,
            kind = BrowseKind.TV_SHOWS,
            title = "动画",
            landscape = false,
            actions = libraryActions(onJump = { jumped += it.itemId }),
            overview = overview,
        )
    }

    @Test
    fun 从网格移过去落在这一年_放不下的年份滚动着露出来() {
        show()
        screen.assertFocused("2026 年第 1 部")
        repeat(6) { screen.press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        screen.assertFocused("2026")
        repeat(30) { screen.press(KeyEvent.KEYCODE_DPAD_DOWN) }
        screen.node("1996").assertIsDisplayed()
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("1996-1"), jumped)
    }

    @Test
    fun 简介放不下时从网格往上移得到_按下看全文() {
        show(overview = "一个很长的系列。".repeat(60))
        screen.assertFocused("2026 年第 1 部")
        screen.press(KeyEvent.KEYCODE_DPAD_UP)
        screen.assertFocused("一个很长的系列。")
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        screen.awaitWindow()
        screen.press(KeyEvent.KEYCODE_BACK)
        screen.awaitWindow()
        screen.assertFocused("一个很长的系列。")
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN)
        screen.assertFocused("2026 年第 1 部")
    }

    @Test
    fun 短的简介焦点不经过() {
        show(overview = "一个系列。")
        screen.node("一个系列。").assertIsDisplayed()
        screen.press(KeyEvent.KEYCODE_DPAD_UP)
        screen.compose.onAllNodes(isFocused() and hasText("一个系列。")).assertCountEquals(0)
    }
}
