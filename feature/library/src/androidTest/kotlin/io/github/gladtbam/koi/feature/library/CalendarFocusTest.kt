package io.github.gladtbam.koi.feature.library

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasContentDescription
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.core.uitest.KoiScreen
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 播出日历：读完以后焦点在第一部上，换列法时留在按钮上，在后台刷新时不乱跑。 */
class CalendarFocusTest {

    @get:Rule
    val screen = KoiScreen()

    /** 星期二。 */
    private val today = LocalDate.of(2026, 12, 22)
    private var state by mutableStateOf(CalendarUiState())
    private val opened = mutableListOf<String>()

    private fun weekly(vararg days: Pair<DayOfWeek, List<String>>) = CalendarUiState(
        CalendarView.WEEKLY,
        CalendarContent.Weekly(
            today,
            days.map { (day, names) ->
                WeeklyDay(
                    day,
                    names.map { name ->
                        val newest = MediaItem("$name-e", MediaType.EPISODE, "TBA", seasonNumber = 1, episodeNumber = 7)
                        WeeklySeries(
                            MediaItem(name, MediaType.SERIES, name),
                            UpcomingEpisode(newest, today.minusDays(7), available = true),
                        )
                    },
                )
            },
        ),
    )

    private fun upcoming(vararg names: String) = CalendarUiState(
        CalendarView.UPCOMING,
        CalendarContent.Upcoming(
            today,
            listOf(
                UpcomingDay(
                    today,
                    names.map {
                        UpcomingEpisode(
                            MediaItem(it, MediaType.EPISODE, "TBA", seriesName = it),
                            today,
                            available = true,
                        )
                    },
                ),
            ).filter { it.episodes.isNotEmpty() },
        ),
    )

    private fun text(id: Int) = screen.compose.activity.getString(id)

    private fun awaitFocus(text: String) = screen.compose.waitUntil(WAIT_MS) { screen.hasFocus(text) }

    /** 换列法时先显示正在读。 */
    private fun show() = screen.show {
        CalendarPage(
            uiState = state,
            libraryName = "动画",
            onShow = { state = CalendarUiState(it) },
            onRetry = { state = CalendarUiState(state.view) },
            onOpenItem = { opened += it },
            onItemMenu = {},
        )
    }

    @Test
    fun 读完后焦点在今天的第一部上_写着最新的一集() {
        show()
        state = weekly(DayOfWeek.TUESDAY to listOf("甲", "乙"), DayOfWeek.FRIDAY to listOf("丙"))
        awaitFocus("甲")
        screen.press(KEYCODE_DPAD_RIGHT)
        awaitFocus("乙")
        screen.press(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER)
        screen.compose.waitUntil(WAIT_MS) { opened == listOf("丙") }
    }

    @Test
    fun 换列法时焦点留在按钮上_读完往下才进列表() {
        show()
        state = weekly(DayOfWeek.TUESDAY to listOf("甲"))
        awaitFocus("甲")
        screen.press(KEYCODE_DPAD_UP)
        // 上次选的按钮是哪个不一定，先到最右边
        screen.press(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER)
        screen.compose.waitUntil(WAIT_MS) { state.view == CalendarView.UPCOMING }
        awaitFocus(text(R.string.library_calendar_upcoming))
        state = upcoming("某一集")
        screen.compose.waitForIdle()
        awaitFocus(text(R.string.library_calendar_upcoming))
        screen.press(KEYCODE_DPAD_DOWN)
        awaitFocus("某一集")
    }

    @Test
    fun 换过去读不到_重试读完后焦点在第一条上_不停在按钮上() {
        show()
        state = weekly(DayOfWeek.TUESDAY to listOf("甲"))
        awaitFocus("甲")
        state = CalendarUiState(CalendarView.UPCOMING, CalendarContent.Error(ServerError.UNREACHABLE))
        awaitFocus(text(io.github.gladtbam.koi.core.ui.R.string.ui_retry))
        screen.press(KEYCODE_DPAD_CENTER)
        screen.compose.waitUntil(WAIT_MS) { state.content == CalendarContent.Loading }
        screen.compose.waitForIdle()
        state = upcoming("某一集")
        awaitFocus("某一集")
    }

    @Test
    fun 第一次就读不到时换列法_正在读和读完后焦点都在按下的按钮上() {
        show()
        state = CalendarUiState(CalendarView.WEEKLY, CalendarContent.Error(ServerError.UNREACHABLE))
        awaitFocus(text(io.github.gladtbam.koi.core.ui.R.string.ui_retry))
        screen.press(KEYCODE_DPAD_UP)
        screen.press(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER)
        screen.compose.waitUntil(WAIT_MS) { state.view == CalendarView.UPCOMING }
        awaitFocus(text(R.string.library_calendar_upcoming))
        state = upcoming("某一集")
        screen.compose.waitForIdle()
        awaitFocus(text(R.string.library_calendar_upcoming))
    }

    @Test
    fun 读屏念出星期几() {
        show()
        state = weekly(today.dayOfWeek to listOf("甲"), today.plusDays(2).dayOfWeek to listOf("乙"))
        awaitFocus("甲")
        val locale = screen.compose.activity.resources.configuration.locales[0]
        val day = today.plusDays(2).dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, locale)
        screen.compose.onNode(
            hasContentDescription("乙", substring = true) and hasContentDescription(day, substring = true),
        )
            .assertExists()
    }

    @Test
    fun 没有可列的时焦点在按钮上() {
        show()
        state = weekly()
        awaitFocus(text(R.string.library_calendar_weekly))
    }

    @Test
    fun 在后台刷新后那部没有了_焦点到顶上它位置的那部() {
        show()
        state = weekly(DayOfWeek.TUESDAY to listOf("甲", "乙"), DayOfWeek.FRIDAY to listOf("丙"))
        awaitFocus("甲")
        screen.press(KEYCODE_DPAD_RIGHT)
        awaitFocus("乙")
        state = weekly(DayOfWeek.TUESDAY to listOf("甲"), DayOfWeek.FRIDAY to listOf("丙"))
        awaitFocus("丙")
        assertEquals(emptyList<String>(), opened)
    }

    private companion object {
        const val WAIT_MS = 5_000L
    }
}
