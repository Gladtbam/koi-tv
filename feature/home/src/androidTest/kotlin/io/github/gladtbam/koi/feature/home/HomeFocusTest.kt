package io.github.gladtbam.koi.feature.home

import android.os.SystemClock
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.activity.compose.BackHandler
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
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeStyle
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlayingElsewhere
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

/** 首页的焦点：移动、点击，还有焦点所在的卡片没了以后。 */
class HomeFocusTest {

    @get:Rule
    val screen = KoiScreen()

    private fun films(row: String) = List(5) { MediaItem(id = "$row$it", type = MediaType.MOVIE, name = "$row$it") }

    private var rows by mutableStateOf<List<HomeRow>>(
        listOf(
            HomeRow.Items("next", RowTitle.NextUp, CardStyle.THUMB, films("甲")),
            HomeRow.Items("favorites", RowTitle.Favorites, CardStyle.POSTER, films("乙")),
        ),
    )
    private var elsewhere by mutableStateOf(emptyList<ElsewhereItem>())
    private var loading by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private var sidebarFocused = 0
    private val opened = mutableListOf<String>()
    private val taken = mutableListOf<String>()

    private fun show() = screen.show { Content() }

    @Composable
    private fun Content() {
        HomeScreenContent(
            uiState = HomeUiState(
                accountName = "小明",
                serverName = "家里",
                content = when {
                    loading -> HomeContent.Loading
                    failed -> HomeContent.Error(ServerError.UNREACHABLE)
                    else -> HomeContent.Rows(rows)
                },
            ),
            onItemClick = { opened += it.id },
            onItemMenu = { item, _, inNextUp -> opened += "菜单${item.id}$inNextUp" },
            onOpenRow = {},
            onRetry = {},
            onLogout = {},
            elsewhere = elsewhere,
            onTakeOver = { taken += it.sessionId },
        )
    }

    private val sidebar = FocusRequester()

    private fun showWithSidebar() = screen.show {
        Row {
            Box(
                Modifier.size(80.dp).focusRequester(sidebar).onFocusChanged { if (it.isFocused) sidebarFocused++ }
                    .focusable().semantics { contentDescription = "侧栏" },
            )
            Content()
        }
    }

    private fun change(block: () -> Unit) {
        screen.compose.runOnUiThread(block)
        screen.compose.waitForIdle()
    }

    @Test
    fun 一开始在第一张_回到一行时在原来那张() {
        show()
        screen.assertFocused("甲0")
        screen.press(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP)
        screen.assertFocused("甲2")
    }

    @Test
    fun 翻到下面按返回先回到第一行_再按才离开() {
        rows = List(8) { HomeRow.Items("row$it", RowTitle.Favorites, CardStyle.POSTER, films("$it-")) }
        var left = 0
        screen.show {
            BackHandler { left++ }
            Content()
        }
        // 只往下翻了一行：照原来的，直接离开
        screen.press(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_BACK)
        assertEquals(1, left)
        repeat(5) { screen.press(KEYCODE_DPAD_DOWN) }
        screen.press(KEYCODE_BACK)
        screen.assertFocused("0-1")
        assertEquals(1, left)
        screen.press(KEYCODE_BACK)
        assertEquals(2, left)
    }

    @Test
    fun 点一下打开_按住出菜单() {
        show()
        screen.tap("乙1")
        screen.longPress("甲1")
        assertEquals(listOf("乙1", "菜单甲1true"), opened)
    }

    @Test
    fun 有焦点的卡片没了_焦点到补上来的那张() {
        show()
        screen.press(KEYCODE_DPAD_RIGHT)
        change { rows = listOf(HomeRow.Items("next", RowTitle.NextUp, CardStyle.THUMB, films("甲").drop(2)), rows[1]) }
        screen.press(KEYCODE_DPAD_CENTER)
        assertEquals(1, opened.size)
        assertEquals(true, opened.single() in setOf("甲2", "甲3"))
    }

    @Test
    fun 右上角的卡片能到_没了以后焦点回到第一行() {
        elsewhere = listOf(
            ElsewhereItem(
                PlayingElsewhere("s1", "手机", "丙", 60_000, canStop = true),
                MediaItem(id = "丙", type = MediaType.MOVIE, name = "正在看的"),
            ),
        )
        show()
        screen.assertFocused("甲0")
        screen.press(KEYCODE_DPAD_UP)
        screen.assertFocused("正在看的")
        screen.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("s1"), taken)
        change { elsewhere = emptyList() }
        screen.assertFocused("甲0")
    }

    @Test
    fun 从右上角的卡片移到侧栏_焦点留在侧栏() {
        elsewhere = listOf(
            ElsewhereItem(
                PlayingElsewhere("s1", "手机", "丙", 60_000, canStop = true),
                MediaItem(id = "丙", type = MediaType.MOVIE, name = "正在看的"),
            ),
        )
        showWithSidebar()
        screen.press(KEYCODE_DPAD_UP)
        screen.assertFocused("正在看的")
        change { sidebar.requestFocus() }
        // 被拉回去要等几帧
        SystemClock.sleep(300)
        screen.compose.waitForIdle()
        screen.assertFocused("侧栏")
    }

    @Test
    fun 还在加载时移到侧栏_读到了也不抢焦点() {
        loading = true
        showWithSidebar()
        change { sidebar.requestFocus() }
        change { loading = false }
        SystemClock.sleep(300)
        screen.compose.waitForIdle()
        screen.assertFocused("侧栏")
    }

    @Test
    fun 一直等着的_读到了焦点在第一张上_侧栏不闪一下() {
        loading = true
        showWithSidebar()
        screen.assertFocused(LOADING)
        val before = sidebarFocused
        change { loading = false }
        screen.assertFocused("甲0")
        assertEquals("焦点不能先跳到侧栏再回来，侧栏会展开一下", before, sidebarFocused)
    }

    @Test
    fun 还在加载时移到侧栏_读取失败也不抢焦点() {
        loading = true
        showWithSidebar()
        change { sidebar.requestFocus() }
        change {
            failed = true
            loading = false
        }
        SystemClock.sleep(300)
        screen.compose.waitForIdle()
        screen.assertFocused("侧栏")
    }

    @Test
    fun 一直等着的_读取失败焦点在重试上_重试后接着等() {
        loading = true
        showWithSidebar()
        change {
            failed = true
            loading = false
        }
        screen.assertFocused(RETRY)
        change { loading = true }
        screen.assertFocused(LOADING)
    }

    @Test
    fun 加载时换了主题_焦点还在页面上_读到了到第一张() {
        loading = true
        showWithSidebar()
        change { screen.theme = KoiThemeStyle.SKY }
        screen.assertFocused(LOADING)
        change { loading = false }
        screen.assertFocused("甲0")
        change { screen.theme = KoiThemeStyle.BLUE }
        screen.assertFocused("甲0")
    }

    @Test
    fun 重试马上又失败_焦点还在重试上() {
        failed = true
        showWithSidebar()
        screen.assertFocused(RETRY)
        // 连接被拒绝时几毫秒就有结果：加载的那一页刚显示出来，还没来得及要焦点
        val clock = screen.compose.mainClock
        clock.autoAdvance = false
        screen.compose.runOnUiThread { loading = true }
        clock.advanceTimeByFrame()
        screen.compose.runOnUiThread { loading = false }
        clock.advanceTimeByFrame()
        clock.autoAdvance = true
        screen.compose.waitForIdle()
        screen.assertFocused(RETRY)
    }

    @Test
    fun 读到以后移到侧栏_换了主题不抢焦点() {
        showWithSidebar()
        screen.assertFocused("甲0")
        change { sidebar.requestFocus() }
        change { screen.theme = KoiThemeStyle.SKY }
        SystemClock.sleep(300)
        screen.compose.waitForIdle()
        assertFalse("首页把焦点拿走了", screen.hasFocus("甲"))
    }

    private companion object {
        const val LOADING = "Loading"
        const val RETRY = "Retry"
    }
}
