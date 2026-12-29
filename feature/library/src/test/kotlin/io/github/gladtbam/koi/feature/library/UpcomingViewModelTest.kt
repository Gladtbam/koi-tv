package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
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

class UpcomingViewModelTest {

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

    @Test
    fun `读取失败后可以重试`() = runTest {
        val service = FakeMediaLibraryService()
        service.upcoming = ServerResult.Failure(ServerError.UNREACHABLE)
        val viewModel = UpcomingViewModel("lib-1", FakeSessionRepository(), service, events)
        assertEquals(UpcomingUiState.Error(ServerError.UNREACHABLE), viewModel.uiState.value)

        service.upcoming = ServerResult.Success(listOf(episode("a", LocalDate.now())))
        viewModel.retry()
        assertTrue((viewModel.uiState.value as UpcomingUiState.Loaded).days.isNotEmpty())
    }

    @Test
    fun `媒体库里有变化时在后台重新读，没读到就留着原来的`() = runTest {
        val service = FakeMediaLibraryService()
        service.upcoming = ServerResult.Success(listOf(episode("a", LocalDate.now())))
        val viewModel = UpcomingViewModel("lib-1", FakeSessionRepository(), service, events)
        showing(viewModel.uiState)
        fun ids() = (viewModel.uiState.value as UpcomingUiState.Loaded).days.flatMap { it.episodes }.map { it.item.id }

        service.upcoming = ServerResult.Failure(ServerError.UNREACHABLE)
        events.onServerChanged()
        assertEquals(listOf("a"), ids())

        service.upcoming = ServerResult.Success(listOf(episode("b", LocalDate.now())))
        events.onServerChanged()
        assertEquals(listOf("b"), ids())
    }
}
