package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PersonDetail
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.showing
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PersonViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val service = FakeMediaLibraryService()
    private val sessions = FakeSessionRepository()
    private val playbackEvents = PlaybackEvents()

    private fun viewModel(personId: String = "p1") =
        PersonViewModel(personId, sessions, service, playbackEvents).also { showing(it.uiState) }

    private val person = PersonDetail(
        id = "p1",
        name = "某人",
        overview = "简介",
        birthDate = LocalDate.of(1962, 6, 22),
        deathDate = null,
        birthPlace = "香港",
        image = null,
    )

    private fun item(id: String, type: MediaType, played: Boolean = false) =
        MediaItem(id = id, type = type, name = id, played = played)

    private fun PersonViewModel.loaded() = uiState.value as PersonUiState.Loaded

    @Test
    fun `作品按电影、剧集、单集分开，保持服务器给的顺序`() = runTest {
        service.persons["p1"] = ServerResult.Success(person)
        service.personWorks["p1"] = ServerResult.Success(
            listOf(
                item("e1", MediaType.EPISODE),
                item("m2", MediaType.MOVIE),
                item("s1", MediaType.SERIES),
                item("v1", MediaType.VIDEO),
                item("m1", MediaType.MOVIE),
            ),
        )

        val state = viewModel().loaded()

        assertEquals(person, state.person)
        assertEquals(listOf("m2", "v1", "m1"), state.movies.map { it.id })
        assertEquals(listOf("s1"), state.series.map { it.id })
        assertEquals(listOf("e1"), state.episodes.map { it.id })
    }

    @Test
    fun `没有作品时也显示人物资料`() = runTest {
        service.persons["p1"] = ServerResult.Success(person)
        service.personWorks["p1"] = ServerResult.Success(emptyList())

        assertTrue(viewModel().loaded().isEmpty)
    }

    @Test
    fun `人物或作品读取失败时显示错误，重试成功后显示内容`() = runTest {
        service.persons["p1"] = ServerResult.Success(person)
        service.personWorks["p1"] = ServerResult.Failure(ServerError.UNREACHABLE)
        val viewModel = viewModel()
        assertEquals(PersonUiState.Error(ServerError.UNREACHABLE), viewModel.uiState.value)

        service.personWorks["p1"] = ServerResult.Success(listOf(item("m1", MediaType.MOVIE)))
        viewModel.retry()

        assertEquals(listOf("m1"), viewModel.loaded().movies.map { it.id })
    }

    @Test
    fun `令牌失效时删掉本地会话`() = runTest {
        service.persons["p1"] = ServerResult.Failure(ServerError.SESSION_EXPIRED)
        service.personWorks["p1"] = ServerResult.Success(emptyList())

        viewModel()

        assertNull(sessions.active)
    }

    @Test
    fun `作品看完或标记后在后台刷新，失败时保留原来的内容`() = runTest {
        service.persons["p1"] = ServerResult.Success(person)
        service.personWorks["p1"] = ServerResult.Success(listOf(item("m1", MediaType.MOVIE)))
        val viewModel = viewModel()

        service.personWorks["p1"] = ServerResult.Success(listOf(item("m1", MediaType.MOVIE, played = true)))
        playbackEvents.onUserDataChanged("m1")
        assertTrue(viewModel.loaded().movies.single().played)

        service.personWorks["p1"] = ServerResult.Failure(ServerError.UNREACHABLE)
        playbackEvents.onUserDataChanged("m1")
        assertTrue(viewModel.loaded().movies.single().played)
        assertEquals(3, service.personItemRequests)
    }
}
