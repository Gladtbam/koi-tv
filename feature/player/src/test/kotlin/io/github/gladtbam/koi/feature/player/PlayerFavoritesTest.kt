package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.UserDataActions
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PartNumber
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.FakeStoppedReports
import io.github.gladtbam.koi.core.testing.testSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerFavoritesTest {
    private val stage = stage()
    private val notices = mutableListOf<PlayerNotice>()
    private val saved = mutableListOf<Pair<String, Boolean>>()
    private var seriesFavorite = false
    private val favorites = mutableSetOf<String>()
    private var readings = 0
    private var hold: CompletableDeferred<Unit>? = null
    private var readFailure: ServerError? = null
    private var saveFailure: ServerError? = null
    private val details = FakeLibrary()

    private val library = object : MediaLibraryService by details {
        override suspend fun itemDetail(session: Session, itemId: String) = run {
            readings++
            hold?.await()
            val favorite = if (itemId == "series") seriesFavorite else itemId in favorites
            readFailure?.let { ServerResult.Failure(it) }
                ?: ServerResult.Success(itemDetail(movie(itemId).copy(favorite = favorite)))
        }

        override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> {
            saved += itemId to favorite
            return saveFailure?.let { ServerResult.Failure(it) } ?: ServerResult.Success(Unit)
        }
    }

    private fun TestScope.favorites(page: CoroutineScope = backgroundScope) = PlayerFavorites.Factory(
        library,
        UserDataActions(
            FakeSessionRepository(testSession),
            library,
            FakeStoppedReports(),
            PlaybackEvents(),
            backgroundScope,
        ),
    ).create(page, stage, notices::add)

    private val marks get() = stage.ready!!.favoriteMarks

    @Test
    fun `打开面板时读整部剧的，同一部剧只读一次`() = runTest {
        seriesFavorite = true
        val favorites = favorites()
        assertNull(marks.series)
        favorites.load()
        runCurrent()
        assertEquals(FavoriteMarks(item = false, series = true), marks)

        // 下一集还是这部剧
        stage.playing = playing(episode("e2"))
        stage.show(PlayerUiState.Ready(item = episode("e2")))
        favorites.load()
        runCurrent()
        assertEquals(true, marks.series)
        assertEquals(1, readings)
    }

    @Test
    fun `收藏这一集和整部剧，没存上就改回来`() = runTest {
        val favorites = favorites()
        favorites.set(favorite = true, wholeSeries = false)
        favorites.set(favorite = true, wholeSeries = true)
        assertEquals(FavoriteMarks(item = true, series = true), marks)
        runCurrent()
        assertEquals(listOf("e1" to true, "series" to true), saved)
        assertEquals(emptyList<PlayerNotice>(), notices)

        saveFailure = ServerError.UNREACHABLE
        favorites.set(favorite = false, wholeSeries = true)
        runCurrent()
        assertEquals(FavoriteMarks(item = true, series = true), marks)
        assertEquals(listOf(PlayerNotice.FAVORITE_FAILED), notices)
    }

    @Test
    fun `面板上刚改了，晚到的旧结果不盖掉它`() = runTest {
        val favorites = favorites()
        hold = CompletableDeferred()
        favorites.load()
        runCurrent()
        favorites.set(favorite = true, wholeSeries = true)
        hold!!.complete(Unit)
        runCurrent()
        assertEquals(true, marks.series)
    }

    @Test
    fun `按键先看整部剧收藏了没有，再反过来`() = runTest {
        seriesFavorite = true
        val favorites = favorites()
        favorites.toggle()
        runCurrent()
        favorites.toggle()
        runCurrent()
        assertEquals(listOf("series" to false, "series" to true), saved)
        assertEquals(listOf(PlayerNotice.FAVORITE_REMOVED, PlayerNotice.FAVORITE_ADDED), notices)
    }

    @Test
    fun `连着按两下都没存上，退回最开始的；令牌失效时不提示`() = runTest {
        seriesFavorite = true
        saveFailure = ServerError.UNREACHABLE
        val favorites = favorites()
        favorites.toggle()
        favorites.toggle()
        runCurrent()
        assertEquals(listOf("series" to false, "series" to true), saved)
        assertEquals(true, marks.series)

        notices.clear()
        saveFailure = ServerError.SESSION_EXPIRED
        favorites.set(favorite = false, wholeSeries = true)
        runCurrent()
        assertEquals(true, marks.series)
        assertEquals(emptyList<PlayerNotice>(), notices)
    }

    @Test
    fun `按完马上退出播放，还没读到整部剧的也存上`() = runTest {
        hold = CompletableDeferred()
        val page = CoroutineScope(backgroundScope.coroutineContext + Job(backgroundScope.coroutineContext[Job]))
        favorites(page).toggle()
        runCurrent()
        page.cancel()
        hold!!.complete(Unit)
        runCurrent()
        assertEquals(listOf("series" to true), saved)
    }

    @Test
    fun `影片的第二段算整部影片的，换过去还是刚才收藏的样子`() = runTest {
        favorites += "m1"
        val second = movie("m2").copy(part = PartNumber("m1", number = 2, count = 3))
        stage.playing = playing(second)
        stage.show(PlayerUiState.Ready(item = second))
        val favorites = favorites()
        favorites.load()
        runCurrent()
        assertEquals(FavoriteMarks(item = true), marks)
        favorites.toggle()
        runCurrent()
        assertEquals(listOf("m1" to false), saved)

        val third = movie("m3").copy(part = PartNumber("m1", number = 3, count = 3))
        stage.playing = playing(third)
        stage.show(PlayerUiState.Ready(item = third.copy(favorite = true)))
        favorites.load()
        assertEquals(FavoriteMarks(item = false), marks)
    }

    @Test
    fun `按键时读不到整部剧，不乱改`() = runTest {
        readFailure = ServerError.UNREACHABLE
        favorites().toggle()
        runCurrent()
        assertEquals(emptyList<Pair<String, Boolean>>(), saved)
        assertEquals(listOf(PlayerNotice.FAVORITE_FAILED), notices)
    }

    @Test
    fun `电影按键收藏它自己，不用先读`() = runTest {
        val film = movie("m1").copy(favorite = true)
        stage.playing = playing(film)
        stage.show(PlayerUiState.Ready(item = film))
        favorites().toggle()
        runCurrent()
        assertEquals(listOf("m1" to false), saved)
        assertEquals(0, readings)
    }
}
