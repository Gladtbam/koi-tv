package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.SeriesStatus
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.showing
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CalendarViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val today = LocalDate.of(2026, 12, 22)
    private val events = PlaybackEvents()

    private fun episode(id: String, date: LocalDate, series: String = "某部剧", number: Int = 1) = UpcomingEpisode(
        item = MediaItem(id, MediaType.EPISODE, "TBA", seriesName = series, seasonNumber = 1, episodeNumber = number),
        airDate = date,
        available = false,
    )

    @Test
    fun `按日期分组，同一天的按剧名和集号排`() {
        val days = upcomingDays(
            listOf(
                episode("c", today.plusDays(2)),
                episode("b2", today, series = "乙", number = 2),
                episode("b1", today, series = "乙", number = 1),
                episode("a", today, series = "丙"),
            ),
            today,
        )

        assertEquals(listOf(today, today.plusDays(2)), days.map { it.date })
        assertEquals(listOf("a", "b1", "b2"), days.first().episodes.map { it.item.id })
    }

    @Test
    fun `没有 ID 的单集各算一集，按下打开整部剧`() {
        val first =
            UpcomingEpisode(
                MediaItem("", MediaType.EPISODE, "TBA", seriesId = "s1", seasonNumber = 3, episodeNumber = 1),
                today,
                false,
            )
        val second = first.copy(item = first.item.copy(episodeNumber = 2))
        val otherSeries = first.copy(item = first.item.copy(seriesId = "s2"))

        val episodes = upcomingDays(listOf(first, second, otherSeries, first), today).single().episodes
        assertEquals(3, episodes.size)
        assertEquals(setOf("s1", "s2"), episodes.map { it.targetId }.toSet())
    }

    @Test
    fun `昨天的和一个月以后的不列`() {
        val days = upcomingDays(
            listOf(
                episode("old", today.minusDays(1)),
                episode("last", today.plusDays(UPCOMING_DAYS - 1L)),
                episode("far", today.plusDays(UPCOMING_DAYS.toLong())),
            ),
            today,
        )

        assertEquals(listOf("last"), days.flatMap { it.episodes }.map { it.item.id })
    }

    private val service = FakeMediaLibraryService()

    private fun viewModel() = CalendarViewModel("lib-1", FakeSessionRepository(), service, events, FakePosterSize())

    private fun CalendarViewModel.content() = uiState.value.content

    private fun CalendarViewModel.ids() = when (val content = content()) {
        is CalendarContent.Weekly -> content.days.flatMap { it.series }.map { it.newest.item.id }
        is CalendarContent.Upcoming -> content.days.flatMap { it.episodes }.map { it.item.id }
        else -> emptyList()
    }

    /** 媒体库里有一部连载中的剧，最新一集 [id] 是昨天播的。 */
    private fun airing(id: String) {
        service.items = listOf(item("s1", MediaType.SERIES))
        val newest = MediaItem(id, MediaType.EPISODE, "TBA", seriesId = "s1", seasonNumber = 1, episodeNumber = 1)
        service.aired =
            ServerResult.Success(listOf(UpcomingEpisode(newest, LocalDate.now().minusDays(1), available = true)))
    }

    @Test
    fun `先列每周更新的，只问连载中的剧，换过去时才读即将播出的`() = runTest {
        airing("a")
        service.upcoming = ServerResult.Success(listOf(episode("soon", LocalDate.now())))
        val viewModel = viewModel()
        assertEquals(listOf("a"), viewModel.ids())
        assertEquals(BrowseFilter(status = SeriesStatus.CONTINUING), service.requests.single().filter)
        assertEquals(listOf("aired"), service.calendarRequests)

        viewModel.show(CalendarView.UPCOMING)
        assertEquals(listOf("soon"), viewModel.ids())
        viewModel.show(CalendarView.WEEKLY)
        assertEquals(listOf("a"), viewModel.ids())
        assertEquals("读过的不再读", listOf("aired", "upcoming"), service.calendarRequests)
    }

    @Test
    fun `单集或者剧有一样读不到就是读取失败，可以重试`() = runTest {
        airing("a")
        val aired = service.aired
        service.aired = ServerResult.Failure(ServerError.UNREACHABLE)
        val viewModel = viewModel()
        assertEquals(CalendarContent.Error(ServerError.UNREACHABLE), viewModel.content())

        service.aired = aired
        service.failures += ServerError.NOT_ALLOWED
        viewModel.retry()
        assertEquals(CalendarContent.Error(ServerError.NOT_ALLOWED), viewModel.content())

        viewModel.retry()
        assertEquals(listOf("a"), viewModel.ids())
    }

    @Test
    fun `媒体库里有变化时在后台重新读，没读到就留着原来的，另一种换过去时再读`() = runTest {
        airing("a")
        service.upcoming = ServerResult.Success(listOf(episode("soon", LocalDate.now())))
        val viewModel = viewModel()
        viewModel.show(CalendarView.UPCOMING)
        viewModel.show(CalendarView.WEEKLY)
        showing(viewModel.uiState)

        service.aired = ServerResult.Failure(ServerError.UNREACHABLE)
        events.onServerChanged()
        assertEquals(listOf("a"), viewModel.ids())

        airing("b")
        service.upcoming = ServerResult.Success(listOf(episode("later", LocalDate.now())))
        events.onServerChanged()
        assertEquals(listOf("b"), viewModel.ids())
        viewModel.show(CalendarView.UPCOMING)
        assertEquals(listOf("later"), viewModel.ids())
    }
}
