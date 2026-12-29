package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PartNumber
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.testSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AfterPlayTest {
    private val settings = FakePlaybackSettingsRepository()
    private val afterPlay = AfterPlay(settings)
    private val finished = mutableListOf<Pair<String, String>>()

    private fun TestScope.listen() {
        afterPlay.finished.onEach { finished += it.id to it.name }.launchIn(backgroundScope)
        runCurrent()
    }

    private suspend fun TestScope.play(item: MediaItem) {
        afterPlay.onFinished(testSession, item)
        runCurrent()
    }

    @Test
    fun `电影按整部算，单集按整部剧算，别的视频不算`() = runTest {
        listen()
        val film = MediaItem(id = "m", type = MediaType.MOVIE, name = "电影")
        play(film)
        play(film.copy(id = "m-cd2", part = PartNumber("m", 2, 2)))
        val episode = MediaItem(id = "e", type = MediaType.EPISODE, name = "大结局", seriesId = "s", seriesName = "剧")
        play(episode)
        play(film.copy(type = MediaType.VIDEO))
        assertEquals(listOf("m" to "电影", "m" to "电影", "s" to "剧"), finished)
    }

    @Test
    fun `设置里关了就不打开`() = runTest {
        listen()
        settings.update { it.copy(suggestAfterPlay = false) }
        play(MediaItem(id = "m", type = MediaType.MOVIE, name = "电影"))
        assertEquals(emptyList<Pair<String, String>>(), finished)
    }
}
