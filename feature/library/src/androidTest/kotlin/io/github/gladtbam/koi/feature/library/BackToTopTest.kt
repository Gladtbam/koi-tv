package io.github.gladtbam.koi.feature.library

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 媒体库往下翻远了时，按返回键先回到第一部，再按一次才离开。 */
class BackToTopTest {

    @get:Rule
    val screen = KoiScreen()

    private fun films(from: Int, to: Int = 300) = LibraryContent.Items(
        (from until to).map { MediaItem(id = "$it", type = MediaType.MOVIE, name = "第 $it 部") },
        totalCount = 300,
        startIndex = from,
        nextIndex = to,
    )

    private var uiState by mutableStateOf(LibraryUiState(content = films(0)))
    private var left = 0

    /** 跳转要等服务器回应，还没读到。 */
    private var slowServer = false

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
        onRetry = {},
        onLoadMore = {},
        onRetryLoadMore = {},
        onLoadEarlier = {},
        onRetryLoadEarlier = {},
        onColumns = {},
        onJump = {
            // 只读开头的一段，焦点所在的那张卡片不在里面了
            if (!slowServer) uiState = uiState.copy(content = films(0, 120), jumpFocus = JumpFocus("0", 1))
        },
        onJumpFocused = { uiState = uiState.copy(jumpFocus = null) },
    )

    private fun show() = screen.show {
        BackHandler { left++ }
        LibraryScreenContent(
            uiState = uiState,
            kind = BrowseKind.MOVIES,
            title = "电影",
            landscape = false,
            actions = actions,
        )
    }

    @Test
    fun 翻远了先回到第一部() {
        show()
        screen.press(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_BACK)
        assertEquals(1, left)
        repeat(8) { screen.press(KEYCODE_DPAD_DOWN) }
        screen.press(KEYCODE_BACK)
        screen.assertFocused("第 0 部")
        assertEquals(1, left)
        screen.press(KEYCODE_BACK)
        assertEquals(2, left)
    }

    @Test
    fun 按字母跳到了后面_前面的还没读时也回到第一部() {
        val index = JumpIndex(
            first = JumpTarget("0", 0),
            linkedMapOf('A' to JumpTarget("0", 0), 'M' to JumpTarget("150", 150)),
            mapOf("0" to 'A', "150" to 'M'),
        )
        uiState = LibraryUiState(content = films(150), jumpIndex = index)
        show()
        repeat(6) { screen.press(KEYCODE_DPAD_DOWN) }
        slowServer = true
        screen.press(KEYCODE_BACK)
        assertEquals(0, left)
        // 服务器一直不回应，再按就离开
        screen.press(KEYCODE_BACK)
        assertEquals(1, left)
        slowServer = false
        uiState = uiState.copy(content = films(149))
        screen.compose.waitForIdle()
        screen.press(KEYCODE_BACK)
        screen.assertFocused("第 0 部")
        assertEquals(1, left)
        screen.press(KEYCODE_BACK)
        assertEquals(2, left)
    }
}
