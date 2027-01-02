package io.github.gladtbam.koi.feature.settings.screensaver

import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.ScreensaverSettings
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeHomeLayoutRepository
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.feature.settings.xiaoming
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ScreensaverSettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private var answer: ServerResult<List<MediaLibrary>> = ServerResult.Success(
        listOf(
            MediaLibrary("anime", "动画", LibraryType.TV_SHOWS, image = null),
            MediaLibrary("music", "音乐", LibraryType.MUSIC, image = null),
            MediaLibrary("movies", "电影", LibraryType.MOVIES, image = null),
        ),
    )
    private val service = object : MediaLibraryService by unused() {
        override suspend fun libraries(session: Session) = answer
    }
    private val layouts = FakeHomeLayoutRepository()
    private val settings = FakePlaybackSettingsRepository()

    private fun viewModel() = ScreensaverSettingsViewModel(
        FakeSessionRepository(xiaoming),
        MediaLibraries(service, CoroutineScope(Dispatchers.Unconfined), { 0 }),
        layouts,
        settings,
    )

    @Test
    fun `列出有电影和剧集的媒体库，去掉的记在这个账号下`() {
        val viewModel = viewModel()
        assertEquals(
            listOf("anime" to true, "movies" to true),
            viewModel.uiState.value.libraries?.map { it.id to it.used },
        )

        viewModel.setLibraryUsed("movies", false)
        assertEquals(
            listOf("anime" to true, "movies" to false),
            viewModel.uiState.value.libraries?.map { it.id to it.used },
        )
        assertEquals(mapOf(xiaoming.key to HomeLayout(screensaverExcluded = setOf("movies"))), layouts.layouts.value)

        viewModel.setLibraryUsed("movies", true)
        assertEquals(emptySet<String>(), layouts.layouts.value.getValue(xiaoming.key).screensaverExcluded)
    }

    @Test
    fun `读不到媒体库时别的几项照样能改`() {
        answer = ServerResult.Failure(ServerError.UNREACHABLE)
        val viewModel = viewModel()
        assertEquals(emptyList<ScreensaverLibrary>(), viewModel.uiState.value.libraries)

        viewModel.update { it.copy(slideSeconds = 60, showTitle = false) }
        assertEquals(ScreensaverSettings(slideSeconds = 60, showTitle = false), settings.current.screensaver)
        assertEquals(60, viewModel.uiState.value.settings.slideSeconds)
    }
}
