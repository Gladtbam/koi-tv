package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackPrefetch
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.RecentBandwidth
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.TrackOrders
import io.github.gladtbam.koi.core.data.VersionChooser
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.model.Bandwidth
import io.github.gladtbam.koi.core.model.FilmPart
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakePlaybackMemoryRepository
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.forServers
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.player.engine.PreloadedVideo
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ItemLoaderTest {
    private val stage = PlayerStage()
    private val session = MutableStateFlow<Session?>(testSession)

    private val library = object : MediaLibraryService by unused() {
        val items = mutableMapOf<String, ServerResult<ItemDetail>>()
        val requested = mutableListOf<String>()

        /** 不为 null 时等它放行才回答。 */
        var gate: CompletableDeferred<Unit>? = null
        var parts = emptyList<FilmPart>()

        override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> {
            requested += itemId
            gate?.await()
            return items.getValue(itemId)
        }

        override suspend fun additionalParts(session: Session, itemId: String) = ServerResult.Success(parts)

        override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String) =
            ServerResult.Success<MediaItem?>(null)
    }

    /** 详情页刚读到的。 */
    private var recent: ItemDetail? = null

    private val started = mutableListOf<LoadedItem>()

    /** 开始播放以外的事。 */
    private val log = mutableListOf<String>()

    private val host = object : ItemLoader.Host {
        override var inGroup = false

        /** 播放队列后面还有的。 */
        var queued: String? = null

        override fun onLoading(request: PlaybackRequest) {
            log += "加载 ${request.itemId}"
        }

        override suspend fun start(item: LoadedItem) {
            started += item
        }

        override fun skipUnplayable(): Boolean = queued?.let { log += "跳到 $it" } != null

        override fun onFailed() {
            log += "放不了"
        }

        override suspend fun expireSession(session: Session) {
            log += "登录失效"
        }
    }

    private lateinit var nextItem: NextItemPreparer
    private lateinit var upNext: UpNext

    /** 提前读好的视频开头。构造函数只给 player:engine 用，里面是什么在这里不要紧。 */
    private val preloaded =
        PreloadedVideo::class.java.constructors.first().newInstance("", 0L, emptyList<Any>()) as PreloadedVideo

    private fun TestScope.loader(): ItemLoader {
        val settings = FakePlaybackSettingsRepository(PlaybackSettings(lowerQualityOnSlowNetwork = true)).forServers()
        val memory = FakePlaybackMemoryRepository()
        val measured = RecentBandwidth { null }
        upNext = UpNext(backgroundScope, library, FakePlaybackSettingsRepository()) { _, _ ->
            ServerResult.Success(null)
        }
        nextItem = NextItemPreparer(backgroundScope, library, upNext, { true }, { _, _ -> preloaded }, { currentTime })
        return ItemLoader(
            stage,
            backgroundScope,
            object : SessionRepository by unused() {
                override val activeSession = this@ItemLoaderTest.session
            },
            library,
            object : PlaybackPrefetch by unused() {
                override fun recentDetail(session: Session, itemId: String) = recent?.takeIf { it.item.id == itemId }
            },
            ItemPreparer(
                library,
                VersionChooser(memory, settings, { _, _, _ -> error("没有用到") }, measured),
                LocalSubtitles(File("没有用到")),
                settings,
                memory,
                unused(),
                TrackOrders { null },
            ),
            PlayPlans(stage, backgroundScope, settings, memory, measured, { Bandwidth(total = 5_000_000) }, {}),
            nextItem,
            PlaybackRequest("e1"),
            host,
        )
    }

    private fun answer(item: MediaItem) = itemDetail(item).also { library.items[item.id] = ServerResult.Success(it) }

    private fun TestScope.expect(vararg events: String) {
        runCurrent()
        assertEquals(events.toList(), log)
        log.clear()
    }

    @Test
    fun `读到详情、量好网速后开始播放`() = runTest {
        val detail = answer(episode("e1"))
        val loader = loader()
        // 上一个停在错误页上
        stage.ui.value = PlayerUiState.Failed(PlayerError.NoMedia)
        loader.load(PlaybackRequest("e1", startPositionMillis = 5_000))
        assertEquals(PlayerUiState.Loading, stage.ui.value)
        expect("加载 e1")
        val item = started.single()
        assertEquals(detail, item.detail)
        assertEquals(testSession, item.session)
        assertEquals(5_000L, item.request.startPositionMillis)
        assertEquals(Bandwidth(total = 5_000_000), item.bandwidth)
        assertNull(item.video)
    }

    @Test
    fun `上一集快播完时读好的，连视频开头一起拿来用，不再读一次`() = runTest {
        answer(episode("e1"))
        val detail = answer(episode("e2"))
        val loader = loader()
        upNext.find(testSession, episode("e1"), queued = listOf("e2"))
        nextItem.watch(testSession)
        advanceTimeBy(60_000)
        assertEquals(listOf("e2"), library.requested)
        loader.load(PlaybackRequest("e2"))
        runCurrent()
        val item = started.single()
        assertSame(detail, item.detail)
        assertSame(preloaded, item.video)
        assertEquals(listOf("e2"), library.requested)
    }

    @Test
    fun `要接着上次看时，用详情里记的位置；没看过的从头放`() = runTest {
        answer(episode("e1").copy(resumePositionMillis = 7_000))
        answer(episode("e2"))
        val loader = loader()
        loader.load(PlaybackRequest("e1", resume = true))
        runCurrent()
        loader.load(PlaybackRequest("e2", startPositionMillis = 9_000, resume = true))
        runCurrent()
        assertEquals(listOf(7_000L, 0L), started.map { it.request.startPositionMillis })
        assertTrue(started.none { it.request.resume })
    }

    @Test
    fun `详情页刚读过的不用再读`() = runTest {
        recent = itemDetail(episode("e1"))
        loader().load(PlaybackRequest("e1"))
        runCurrent()
        assertEquals(recent, started.single().detail)
        assertEquals(emptyList<String>(), library.requested)
    }

    @Test
    fun `还在读时换成了别的、退出了，原来的不会再播起来`() = runTest {
        answer(episode("e1"))
        answer(episode("e2"))
        val gate = CompletableDeferred<Unit>().also { library.gate = it }
        val loader = loader()
        loader.load(PlaybackRequest("e1"))
        runCurrent()
        loader.load(PlaybackRequest("e2"))
        runCurrent()
        assertEquals("e2", loader.request.itemId)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("e2"), started.map { it.detail.item.id })

        library.gate = CompletableDeferred()
        loader.load(PlaybackRequest("e1"))
        runCurrent()
        loader.cancel()
        library.gate?.complete(Unit)
        runCurrent()
        assertEquals(1, started.size)
    }

    @Test
    fun `分段影片上次看到第二段时，改为加载第二段，片名还是整部片的`() = runTest {
        val film = movie("cd1").copy(resumePositionMillis = 60_000)
        library.items["cd1"] = ServerResult.Success(itemDetail(film).copy(partCount = 2))
        answer(movie("cd2"))
        library.parts = listOf(FilmPart("cd2", null, 30_000, lastPlayed = Instant.now()))
        val loader = loader()
        loader.load(PlaybackRequest("cd1", resume = true))
        expect("加载 cd1", "加载 cd2")
        val item = started.single()
        assertEquals("cd2", item.request.itemId)
        assertEquals("cd1", item.detail.item.name)
        assertEquals("cd2", loader.request.itemId)
    }

    @Test
    fun `没有登录时退出，登录失效时交给播放页处理`() = runTest {
        val loader = loader()
        library.items["e1"] = ServerResult.Failure(ServerError.SESSION_EXPIRED)
        loader.load(PlaybackRequest("e1"))
        expect("加载 e1", "登录失效")
        session.value = null
        loader.load(PlaybackRequest("e1"))
        expect("加载 e1")
        assertEquals(PlayerUiState.Finished, stage.ui.value)
    }

    @Test
    fun `放不了时跳到队列的下一个，没有就停在错误页上`() = runTest {
        val loader = loader()
        library.items["e1"] = ServerResult.Failure(ServerError.ITEM_NOT_FOUND)
        host.queued = "e2"
        loader.load(PlaybackRequest("e1"))
        expect("加载 e1", "跳到 e2")
        assertEquals(PlayerUiState.Loading, stage.ui.value)

        // 一起看时由组换，不自己跳
        host.inGroup = true
        loader.load(PlaybackRequest("e1"))
        expect("加载 e1", "放不了")
        host.inGroup = false
        host.queued = null
        loader.load(PlaybackRequest("e1"))
        expect("加载 e1", "放不了")
        assertEquals(PlayerUiState.Failed(PlayerError.Load(ServerError.ITEM_NOT_FOUND)), stage.ui.value)
    }

    @Test
    fun `只是网络断了时不跳，重试还是这一个`() = runTest {
        val loader = loader()
        library.items["e1"] = ServerResult.Failure(ServerError.UNREACHABLE)
        host.queued = "e2"
        loader.load(PlaybackRequest("e1", startPositionMillis = 5_000))
        expect("加载 e1", "放不了")
        assertEquals(PlayerUiState.Failed(PlayerError.Load(ServerError.UNREACHABLE)), stage.ui.value)
        assertEquals(PlaybackRequest("e1", startPositionMillis = 5_000), loader.request)
    }
}
