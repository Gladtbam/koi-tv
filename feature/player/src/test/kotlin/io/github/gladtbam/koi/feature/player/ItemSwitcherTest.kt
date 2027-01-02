package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.FilmPart
import io.github.gladtbam.koi.core.model.FilmParts
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.testSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ItemSwitcherTest {

    private val library = FakeLibrary()
    private var autoPlay = true

    /** 发生过的事：放掉、加载、提示。 */
    private val log = mutableListOf<String>()
    private val loaded = mutableListOf<PlaybackRequest>()
    private var parts: FilmParts? = null
    private var inGroup = false

    /** 睡眠定时还要再播几集；没选时为 null。 */
    private var episodesToGo: Int? = null
    private val toGo = object : EpisodesToGo {
        override val playsOn get() = (episodesToGo ?: 0) > 0

        override fun movedOn(episodes: Int) {
            episodesToGo = episodesToGo?.minus(episodes)
        }
    }
    private lateinit var switcher: ItemSwitcher

    private val host = object : ItemSwitcher.Host {
        override val filmParts get() = parts

        override fun groupNext(): Boolean = inGroup.also { if (it) log += "group next" }

        override fun groupPrevious(): Boolean = inGroup.also { if (it) log += "group previous" }

        override fun release(watched: Boolean) {
            // 结束报告里要的是原来的队列
            log += "release ${switcher.queue.current.itemId}" + if (watched) " watched" else ""
        }

        override fun load(request: PlaybackRequest) {
            switcher.onLoading()
            log += "load ${request.itemId}"
            loaded += request
        }

        override fun showNotice(notice: PlayerNotice) {
            log += notice.name
        }

        override suspend fun expireSession() {
            log += "expire"
        }
    }

    /** 开始播 [ids] 的第一个；有好几个时是手机发来的队列。 */
    private fun TestScope.start(vararg ids: String, item: MediaItem = episode(ids.first()), recorded: Boolean = true) {
        val settings = FakePlaybackSettingsRepository(PlaybackSettings(autoPlayNext = autoPlay))
        val upNext = UpNext(backgroundScope, library, settings) { _, _ -> ServerResult.Success(null) }
        val queue = ids.toList().takeIf { it.size > 1 }.orEmpty()
        switcher = ItemSwitcher(
            PlaybackRequest(itemId = ids.first(), queue = queue, recorded = recorded),
            backgroundScope,
            upNext,
            toGo,
            host,
        )
        started(item)
    }

    private fun TestScope.started(item: MediaItem) {
        switcher.onStarted(testSession, item)
        runCurrent()
    }

    private fun TestScope.expect(vararg events: String) {
        runCurrent()
        assertEquals(events.toList(), log)
        log.clear()
    }

    private val queued get() = switcher.queue.items.map { it.itemId }

    // ---- 上一个、下一个 ----

    @Test
    fun `没有队列时上下一集问服务器，到头了提示`() = runTest {
        library.nextEpisode = { ServerResult.Success(episode("e3")) }
        library.previousEpisode = { ServerResult.Success(episode("e1")) }
        start("e2")
        switcher.next()
        expect("release e2", "load e3")
        library.nextEpisode = { ServerResult.Success(null) }
        started(episode("e3"))
        switcher.next()
        expect("NO_NEXT")
        switcher.previous()
        expect("release e3", "load e1")
        library.previousEpisode = { ServerResult.Failure(ServerError.UNREACHABLE) }
        started(episode("e1"))
        switcher.previous()
        expect("LOOKUP_FAILED")
        library.previousEpisode = { ServerResult.Failure(ServerError.SESSION_EXPIRED) }
        switcher.previous()
        expect("expire")
    }

    @Test
    fun `不是看着片名选的才算没看见`() = runTest {
        library.nextEpisode = { ServerResult.Success(episode("e3")) }
        library.previousEpisode = { ServerResult.Success(episode("e1")) }
        start("e2")
        assertFalse(switcher.arrivedUnseen)
        switcher.next()
        runCurrent()
        assertTrue(switcher.arrivedUnseen)
        started(episode("e3"))
        switcher.play(episode("e7"))
        assertFalse(switcher.arrivedUnseen)
        started(episode("e7"))
        switcher.ended { }
        runCurrent()
        assertTrue(switcher.arrivedUnseen)
        started(episode("e3"))
        switcher.skippedToEnd(otherwise = {}, onSwitched = {})
        runCurrent()
        assertTrue(switcher.arrivedUnseen)
        switcher.undoSkip(PlaybackRequest(itemId = "e3"))
        assertFalse(switcher.arrivedUnseen)
        // 手机上点的是自己选的，组里的别人换的不是
        switcher.play(PlaybackRequest(itemId = "e9"))
        assertFalse(switcher.arrivedUnseen)
        switcher.play(PlaybackRequest(itemId = "e9"), unseen = true)
        assertTrue(switcher.arrivedUnseen)
    }

    @Test
    fun `单独放一部电影时，上一个、下一个什么都不做`() = runTest {
        start("m1", item = movie("m1"))
        switcher.next()
        switcher.previous()
        expect()
    }

    @Test
    fun `还在加载时再按下一集不起作用，不会漏掉队列里的`() = runTest {
        start("a", "b", "c", "d")
        switcher.next()
        expect("release a", "load b")
        repeat(3) { switcher.next() }
        switcher.previous()
        expect()
        assertEquals("b", switcher.queue.current.itemId)
        started(episode("b"))
        switcher.next()
        expect("release b", "load c")
    }

    @Test
    fun `加载不了停在错误页上时，还能换到队列里的前后一个`() = runTest {
        start("a", "b", "c")
        switcher.next()
        expect("release a", "load b")
        switcher.onFailed()
        switcher.next()
        expect("release b", "load c")
        switcher.onFailed()
        switcher.previous()
        expect("release c", "load b")
    }

    @Test
    fun `晚到的上一集不顶掉刚投来的`() = runTest {
        val answer = CompletableDeferred<ServerResult<MediaItem?>>()
        library.previousEpisode = { answer.await() }
        start("e2")
        switcher.previous()
        switcher.play(PlaybackRequest(itemId = "film"))
        expect("release e2", "load film")
        answer.complete(ServerResult.Success(episode("e1")))
        expect()
    }

    @Test
    fun `分段影片先换段，队列不动`() = runTest {
        parts = FilmParts(itemDetail(movie("cd1")), listOf(FilmPart("cd2", null, null, null)))
        start("cd1", "other", item = movie("cd1"))
        switcher.next()
        expect("release cd1", "load cd2")
        assertEquals(listOf("cd1", "other"), queued)
        started(movie("cd2"))
        switcher.previous()
        expect("release cd1", "load cd1")
        started(movie("cd2"))
        switcher.next()
        expect("release cd1", "load other")
    }

    @Test
    fun `转来的队列里也有后面的段时，不放两遍`() = runTest {
        parts = FilmParts(
            itemDetail(movie("cd1")),
            listOf(FilmPart("cd2", null, null, null), FilmPart("cd3", null, null, null)),
        )
        start("cd2", "cd3", "other", item = movie("cd2"))
        switcher.next()
        expect("release cd2", "load cd3")
        started(movie("cd3"))
        switcher.next()
        expect("release cd3", "load other")
    }

    @Test
    fun `跟着一起看的组时由组来换`() = runTest {
        start("e1")
        inGroup = true
        switcher.next()
        switcher.previous()
        expect("group next", "group previous")
    }

    // ---- 播完、跳过片尾 ----

    @Test
    fun `播完了接着放，关了自动播放就结束`() = runTest {
        library.nextEpisode = { ServerResult.Success(episode("e2")) }
        start("e1")
        switcher.ended { log += "finish" }
        expect("release e1", "load e2")
        autoPlay = false
        start("e1")
        switcher.ended { log += "finish" }
        expect("finish")
    }

    @Test
    fun `睡眠定时还要再播几集时，关了自动播放也接着放，换一集数一集`() = runTest {
        autoPlay = false
        episodesToGo = 1
        library.nextEpisode = { ServerResult.Success(episode("e2")) }
        start("e1")
        runCurrent()
        switcher.ended { log += "finish" }
        runCurrent()
        assertEquals(listOf("release e1", "load e2"), log)
        assertEquals(0, episodesToGo)
        // 数完了，照设置停下
        started(episode("e2"))
        runCurrent()
        switcher.ended { log += "finish" }
        runCurrent()
        assertEquals("finish", log.last())
    }

    @Test
    fun `跳过片尾换过去的撤销后，再播几集也加回来；换到分段影片的下一段不算`() = runTest {
        episodesToGo = 2
        library.nextEpisode = { ServerResult.Success(episode("e2")) }
        start("e1")
        runCurrent()
        switcher.skippedToEnd({}, {})
        runCurrent()
        assertEquals(1, episodesToGo)
        switcher.undoSkip(PlaybackRequest(itemId = "e1", exactPosition = true))
        assertEquals(2, episodesToGo)

        parts = FilmParts(itemDetail(movie("cd1")), listOf(FilmPart("cd2", null, null, null)))
        start("cd1", item = movie("cd1"))
        runCurrent()
        switcher.ended {}
        runCurrent()
        assertEquals("load cd2", log.last())
        assertEquals(2, episodesToGo)
    }

    @Test
    fun `按了下一集还在找时播完了，关了自动播放也接着放`() = runTest {
        autoPlay = false
        val answer = CompletableDeferred<ServerResult<MediaItem?>>()
        library.nextEpisode = { answer.await() }
        start("e1")
        switcher.next()
        switcher.ended { log += "finish" }
        expect()
        answer.complete(ServerResult.Success(episode("e2")))
        expect("release e1", "load e2")
    }

    @Test
    fun `跳过片尾时连按几下只换一次，换过去的算看完，还能换回来`() = runTest {
        start("a", "b", "c")
        var switched = 0
        val answer = CompletableDeferred<ServerResult<MediaItem?>>()
        // 关了自动播放时要先问服务器，队列是不是它自己加上的
        autoPlay = false
        start("a", "b", "c")
        library.nextEpisode = { answer.await() }
        repeat(3) { switcher.skippedToEnd(otherwise = { log += "seek" }, onSwitched = { switched++ }) }
        expect()
        answer.complete(ServerResult.Success(null))
        expect("release a watched", "load b")
        assertEquals(1, switched)
        assertEquals("b", switcher.queue.current.itemId)
        started(episode("b"))
        switcher.add(listOf("x"), next = false)
        switcher.undoSkip(PlaybackRequest(itemId = "a", startPositionMillis = 1, exactPosition = true))
        expect("release b", "load a")
        assertEquals("a", switcher.queue.current.itemId)
        assertEquals(listOf("a", "b", "c", "x"), queued)
    }

    @Test
    fun `不记录时接着放的也不记录、从头放，另外发来的照常`() = runTest {
        val started = episode("e2").copy(resumePositionMillis = 60_000)
        library.nextEpisode = { ServerResult.Success(started) }
        start("e1", recorded = false)
        switcher.next()
        runCurrent()
        assertEquals(PlaybackRequest(itemId = "e2", recorded = false), loaded.last())
        started(started)
        // 撤销跳过要回到原来的位置
        switcher.undoSkip(PlaybackRequest(itemId = "e1", startPositionMillis = 5_000, exactPosition = true))
        assertEquals(
            PlaybackRequest(itemId = "e1", startPositionMillis = 5_000, exactPosition = true, recorded = false),
            loaded.last(),
        )
        switcher.play(PlaybackRequest(itemId = "film", startPositionMillis = 7_000))
        assertEquals(PlaybackRequest(itemId = "film", startPositionMillis = 7_000), loaded.last())
        started(episode("film"))
        switcher.play(started)
        assertEquals(PlaybackRequest(itemId = "e2", startPositionMillis = 60_000), loaded.last())
    }

    @Test
    fun `不记录时放队列里的，也不接着上次看到的地方`() = runTest {
        start("a", "b", recorded = false)
        switcher.next()
        runCurrent()
        assertEquals(PlaybackRequest(itemId = "b", recorded = false), loaded.last())
    }

    @Test
    fun `跳过片尾后没有要接着放的，跳到片尾`() = runTest {
        start("e1")
        switcher.skippedToEnd(otherwise = { log += "seek" }, onSwitched = { log += "switched" })
        expect("seek")
    }

    @Test
    fun `还在找下一项时自己跳走了，就不换了`() = runTest {
        val waits = listOf<() -> Unit>(
            { switcher.skippedToEnd(otherwise = { log += "seek" }, onSwitched = { log += "switched" }) },
            { switcher.ended { log += "finish" } },
        )
        for (wait in waits) {
            val answer = CompletableDeferred<ServerResult<MediaItem?>>()
            library.nextEpisode = { answer.await() }
            start("e1")
            wait()
            switcher.onSeek()
            answer.complete(ServerResult.Success(episode("e2")))
            expect()
        }
    }

    @Test
    fun `按了下一集还在找时自己跳走了，照样换`() = runTest {
        val answer = CompletableDeferred<ServerResult<MediaItem?>>()
        library.nextEpisode = { answer.await() }
        start("e1")
        switcher.next()
        switcher.onSeek()
        answer.complete(ServerResult.Success(episode("e2")))
        expect("release e1", "load e2")
    }

    @Test
    fun `播完了还在找下一项时又按上一集、下一集，没有可换的就退出，不停在最后一帧`() = runTest {
        for (press in listOf<Pair<() -> Unit, PlayerNotice>>(
            { switcher.next() } to PlayerNotice.NO_NEXT,
            { switcher.previous() } to PlayerNotice.NO_PREVIOUS,
        )) {
            val answer = CompletableDeferred<ServerResult<MediaItem?>>()
            library.nextEpisode = { answer.await() }
            library.previousEpisode = { ServerResult.Success(null) }
            start("e1")
            switcher.ended { log += "finish" }
            press.first()
            answer.complete(ServerResult.Success(null))
            expect(press.second.name, "finish")
        }
    }

    @Test
    fun `快播完时按了上一集还在找，播完、自动跳过片尾都不顶掉它，没有上一集才接着放`() = runTest {
        library.nextEpisode = { ServerResult.Success(episode("e3")) }
        for ((found, expected) in listOf(
            episode("e1") to arrayOf("release e2", "load e1"),
            null to arrayOf("NO_PREVIOUS", "release e2", "load e3"),
        )) {
            val answer = CompletableDeferred<ServerResult<MediaItem?>>()
            library.previousEpisode = { answer.await() }
            start("e2")
            assertFalse(switcher.isFindingPrevious)
            switcher.previous()
            assertTrue(switcher.isFindingPrevious)
            switcher.skippedToEnd(otherwise = { log += "seek" }, onSwitched = {})
            switcher.ended { log += "finish" }
            expect()
            answer.complete(ServerResult.Success(found))
            expect(*expected)
        }
    }

    @Test
    fun `播完后又跳回去看了，按下一集没有可换的时不退出`() = runTest {
        val answer = CompletableDeferred<ServerResult<MediaItem?>>()
        library.nextEpisode = { answer.await() }
        start("e1")
        switcher.ended { log += "finish" }
        switcher.next()
        switcher.onSeek()
        answer.complete(ServerResult.Success(null))
        expect("NO_NEXT")
    }

    @Test
    fun `关了自动播放，按了下一集还在找时跳过片尾，照样换`() = runTest {
        autoPlay = false
        val answer = CompletableDeferred<ServerResult<MediaItem?>>()
        library.nextEpisode = { answer.await() }
        start("e1")
        switcher.next()
        switcher.skippedToEnd(otherwise = { log += "seek" }, onSwitched = { log += "switched" })
        answer.complete(ServerResult.Success(episode("e2")))
        expect("release e1 watched", "load e2", "switched")
    }

    // ---- 播放队列 ----

    @Test
    fun `放不了的跳过，没有可换的时停在错误页上`() = runTest {
        start("a", "b", "c")
        switcher.next()
        expect("release a", "load b")
        assertTrue(switcher.skipUnplayable())
        expect("load c")
        assertFalse(switcher.skipUnplayable())
        expect()
    }

    @Test
    fun `电视上另外选了一集，放完它队列接着放`() = runTest {
        start("a", "b")
        switcher.play(episode("z"))
        expect("release a", "load z")
        started(episode("z"))
        switcher.next()
        expect("release z", "load b")
    }

    @Test
    fun `队列变了才告诉服务器，换了条目重新告诉`() = runTest {
        start("a", "b")
        val items = switcher.unreported!!
        switcher.onReported(items)
        assertNull(switcher.unreported)
        switcher.add(listOf("c"), next = true)
        assertEquals(listOf("a", "c", "b"), switcher.unreported?.map { it.itemId })
        switcher.onReported(switcher.unreported!!)
        switcher.forgetReported()
        assertEquals(3, switcher.unreported?.size)
    }
}
