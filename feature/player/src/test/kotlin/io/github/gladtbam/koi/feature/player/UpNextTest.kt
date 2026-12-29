package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PartNumber
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.testSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UpNextTest {
    private val library = FakeLibrary()
    private var settings = FakePlaybackSettingsRepository(PlaybackSettings(autoPlayNext = true))
    private var movieAfter: MediaItem? = movie("m2")
    private var movieLookups = 0

    private fun upNext(scope: CoroutineScope) = UpNext(scope, library, settings) { _, _ ->
        movieLookups++
        ServerResult.Success(movieAfter)
    }

    // ---- 找下一项 ----

    @Test
    fun `分段影片接着放下一段，不看自动播放的设置，也不用找`() = runTest {
        settings = FakePlaybackSettingsRepository(PlaybackSettings(autoPlayNext = false, autoPlayCollection = false))
        val upNext = upNext(backgroundScope)
        val second = movie("cd2").copy(part = PartNumber("cd1", 2, 2))
        upNext.find(testSession, movie("cd1").copy(part = PartNumber("cd1", 1, 2)), nextPart = second)
        assertEquals("cd2", upNext.awaitAutoPlay()?.id)
        assertEquals(0, movieLookups)
        // 最后一段之后照整部片找
        upNext.find(testSession, second)
        assertNull(upNext.awaitAutoPlay())
    }

    @Test
    fun `播放队列的下一个总是接着放，不看自动播放的设置，也不找下一集`() = runTest {
        settings = FakePlaybackSettingsRepository(PlaybackSettings(autoPlayNext = false, autoPlayCollection = false))
        library.nextEpisode = { ServerResult.Success(episode("e2")) }
        val upNext = upNext(this)
        val queued = listOf("e9", "e10")
        upNext.find(testSession, episode("e1"), queued = queued)
        assertEquals(NextItem(PlaybackRequest(itemId = "e9", resume = true), NextKind.QUEUE), upNext.awaitAutoPlay())
        // 分段影片先放完
        upNext.find(testSession, movie("cd1"), nextPart = movie("cd2"), queued = queued)
        assertEquals("cd2", upNext.awaitAutoPlay()?.id)
        // 队列放完了，和没有时一样
        upNext.find(testSession, episode("e9"))
        assertNull(upNext.awaitAutoPlay())
        assertEquals(NextKind.EPISODE, upNext.await()?.kind)
    }

    @Test
    fun `手机只投一集、服务器把后面的全加上时，关了自动播放就放完一集停下`() = runTest {
        settings = FakePlaybackSettingsRepository(PlaybackSettings(autoPlayNext = false))
        val after = mapOf("e1" to "e2", "e2" to "e3", "e3" to null)
        library.nextEpisode = { id -> ServerResult.Success(after[id]?.let(::episode)) }
        val upNext = upNext(this)
        upNext.find(testSession, episode("e1"), queued = listOf("e2", "e3"))
        assertNull(upNext.awaitAutoPlay())
        // 按“下一集”照样有
        assertEquals("e2", upNext.await()?.id)
        // 特意只投到这一季的倒数第二集
        upNext.find(testSession, episode("e1"), queued = listOf("e2"))
        assertEquals("e2", upNext.awaitAutoPlay()?.id)
        // 问不到时当作特意投的
        library.nextEpisode = { ServerResult.Failure(ServerError.UNREACHABLE) }
        upNext.find(testSession, episode("e1"), queued = listOf("e2", "e3"))
        assertEquals("e2", upNext.awaitAutoPlay()?.id)
    }

    @Test
    fun `等的时候往队列里加了片子，接着放加的`() = runTest {
        library.nextEpisode = { CompletableDeferred<ServerResult<MediaItem?>>().await() }
        val upNext = upNext(backgroundScope)
        upNext.find(testSession, episode("e1"))
        val waiting = async { upNext.awaitAutoPlay() }
        runCurrent()
        upNext.find(testSession, episode("e1"), queued = listOf("x"))
        runCurrent()
        assertEquals("x", waiting.await()?.id)
    }

    @Test
    fun `没有下一集才算最后一集，关了自动播放或者没读到的不算`() = runTest {
        settings = FakePlaybackSettingsRepository(PlaybackSettings(autoPlayNext = false))
        suspend fun isLast(answer: ServerResult<MediaItem?>): Boolean {
            library.nextEpisode = { answer }
            val upNext = upNext(this)
            upNext.find(testSession, episode("e1"))
            assertNull(upNext.awaitAutoPlay())
            return upNext.isLast
        }
        assertTrue(isLast(ServerResult.Success(null)))
        assertFalse(isLast(ServerResult.Success(episode("e2"))))
        assertFalse(isLast(ServerResult.Failure(ServerError.UNREACHABLE)))
    }

    @Test
    fun `剧集接着放下一集，设置里关了自动播放时只有按键才放`() = runTest {
        library.nextEpisode = { ServerResult.Success(episode("e2")) }
        val upNext = upNext(this)
        upNext.find(testSession, episode("e1"))
        assertEquals("e2", upNext.awaitAutoPlay()?.id)

        settings.update { it.copy(autoPlayNext = false) }
        assertNull(upNext.awaitAutoPlay())
        assertEquals("e2", upNext.await()?.id)
    }

    @Test
    fun `电影只有打开了合集连播才找下一部，找到了就接着放`() = runTest {
        settings = FakePlaybackSettingsRepository(PlaybackSettings(autoPlayNext = false, autoPlayCollection = false))
        val upNext = upNext(this)
        upNext.find(testSession, movie("m1"))
        assertNull(upNext.await())
        assertEquals(0, movieLookups)

        settings.update { it.copy(autoPlayCollection = true) }
        upNext.find(testSession, movie("m1"))
        assertEquals("m2", upNext.awaitAutoPlay()?.id)
    }

    @Test
    fun `花絮这类没有下一项`() = runTest {
        val upNext = upNext(this)
        upNext.find(testSession, MediaItem(id = "x", type = MediaType.OTHER, name = "花絮"))
        assertNull(upNext.await())
        assertFalse(upNext.failed)
    }

    @Test
    fun `服务器出错和没有下一集分得开，换了一集就重新算`() = runTest {
        library.nextEpisode = { ServerResult.Failure(ServerError.UNREACHABLE) }
        val upNext = upNext(this)
        upNext.find(testSession, episode("e1"))
        assertNull(upNext.await())
        assertTrue(upNext.failed)

        library.nextEpisode = { ServerResult.Success(null) }
        upNext.find(testSession, episode("e2"))
        assertNull(upNext.await())
        assertFalse(upNext.failed)
    }

    @Test
    fun `开始播放时没问到，要用的时候再问一次`() = runTest {
        library.nextEpisode = { ServerResult.Failure(ServerError.UNREACHABLE) }
        val upNext = upNext(this)
        upNext.find(testSession, episode("e1"))
        advanceUntilIdle()
        assertTrue(upNext.failed)

        library.nextEpisode = { ServerResult.Success(episode("e2")) }
        assertEquals("e2", upNext.awaitAutoPlay()?.id)
        assertFalse(upNext.failed)
        // 已经换成别的了，不再问原来那一集的
        library.nextEpisode = { ServerResult.Failure(ServerError.UNREACHABLE) }
        upNext.find(testSession, episode("e1"))
        advanceUntilIdle()
        upNext.clear()
        library.nextEpisode = { ServerResult.Success(episode("e2")) }
        assertNull(upNext.await())
    }

    @Test
    fun `上一集还没找完就换了，用新的那次的结果`() = runTest {
        val slow = CompletableDeferred<ServerResult<MediaItem?>>()
        library.nextEpisode = { slow.await() }
        val upNext = upNext(this)
        upNext.find(testSession, episode("e1"))
        runCurrent()
        library.nextEpisode = { ServerResult.Success(episode("e3")) }
        upNext.find(testSession, episode("e2"))
        runCurrent()
        slow.complete(ServerResult.Success(episode("e2")))
        runCurrent()
        assertEquals("e3", upNext.await()?.id)
    }

    // ---- 提前读下一项 ----

    private var nearEnd = false

    private fun TestScope.preparer(): NextItemPreparer {
        library.nextEpisode = { ServerResult.Success(episode("e2")) }
        library.details["e2"] = ServerResult.Success(itemDetail(episode("e2")))
        val upNext = upNext(this)
        upNext.find(testSession, episode("e1"))
        return NextItemPreparer(
            this,
            library,
            upNext,
            isTime = { nearEnd },
            preloadVideo = { _, _ -> null },
            now = { currentTime },
        )
    }

    @Test
    fun `快播完时才读，读好的只能用一次`() = runTest {
        val preparer = preparer()
        preparer.watch(testSession)
        advanceTimeBy(60_000)
        assertTrue(library.detailRequests.isEmpty())

        nearEnd = true
        advanceUntilIdle()
        assertEquals(listOf("e2"), library.detailRequests)
        // 视频开头没读成，读好的信息照样用
        assertEquals("e2", preparer.take(testSession, "e2")?.detail?.item?.id)
        assertNull(preparer.take(testSession, "e2"))
    }

    @Test
    fun `播的是别的条目、别的账号，或者太旧时不用`() = runTest {
        val preparer = preparer()
        nearEnd = true
        suspend fun prepare() {
            preparer.watch(testSession)
            advanceTimeBy(10_000)
        }
        prepare()
        assertNull(preparer.take(testSession, "e5"))
        assertNull(preparer.take(testSession, "e2"))
        prepare()
        assertNull(preparer.take(testSession.copy(userId = "user-2"), "e2"))
        prepare()
        advanceTimeBy(9 * 60_000L)
        assertNotNull(preparer.take(testSession, "e2"))
        prepare()
        advanceTimeBy(10 * 60_000L)
        assertNull(preparer.take(testSession, "e2"))
    }

    @Test
    fun `取消以后不再读`() = runTest {
        val preparer = preparer()
        preparer.watch(testSession)
        preparer.cancel()
        nearEnd = true
        advanceUntilIdle()
        assertTrue(library.detailRequests.isEmpty())
    }
}
