package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.data.CollectionIndex
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.Rewatch
import io.github.gladtbam.koi.core.data.Rewatches
import io.github.gladtbam.koi.core.data.TrackOrders
import io.github.gladtbam.koi.core.data.TrackPreference
import io.github.gladtbam.koi.core.data.UserDataActions
import io.github.gladtbam.koi.core.data.VersionChooser
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.subtitles.SubtitleItem
import io.github.gladtbam.koi.core.data.traits
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MissingEpisode
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.VersionSupport
import io.github.gladtbam.koi.core.model.initialAudio
import io.github.gladtbam.koi.core.model.initialSubtitle
import io.github.gladtbam.koi.core.testing.FakeAccountLists
import io.github.gladtbam.koi.core.testing.FakePlaybackMemoryRepository
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.FakeStoppedReports
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.forServers
import io.github.gladtbam.koi.core.testing.showing
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.ui.OverviewPart
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DetailViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val service = FakeMediaLibraryService()
    private val sessions = FakeSessionRepository()

    private val playbackEvents = PlaybackEvents()
    private val memory = FakePlaybackMemoryRepository()
    private val prefetch = FakePlaybackPrefetch()

    private val settings = FakePlaybackSettingsRepository()

    @get:Rule
    val folder = TemporaryFolder()
    private val localSubtitles by lazy { LocalSubtitles(folder.root, io = EmptyCoroutineContext) }

    /** 这台设备能直接播放的版本，其余的要服务器转。 */
    private var directVersions = setOf("4k", "1080p")
    private val versionChooser = VersionChooser(
        memory,
        settings.forServers(),
        { version, _, _ ->
            VersionSupport(
                direct = version.id in directVersions,
                reencodes = version.id !in directVersions,
                losesHdr = false,
            )
        },
        { null },
    )

    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val userData = UserDataActions(sessions, service, FakeStoppedReports(), playbackEvents, scope)

    private val rewatchStore = FakeAccountLists<Rewatch>()
    private val rewatches = Rewatches(rewatchStore, sessions, service, playbackEvents, scope, System::currentTimeMillis)

    private fun viewModel(itemId: String) = hidden(itemId).also { showing(it.uiState) }

    /** [shown] 为 false 时上面盖着别的页面。 */
    private fun TestScope.viewModel(itemId: String, shown: Flow<Boolean>) = hidden(itemId).also { viewModel ->
        backgroundScope.launch(Dispatchers.Unconfined) {
            shown.collectLatest { if (it) viewModel.uiState.collect {} }
        }
    }

    private fun hidden(itemId: String) = DetailViewModel(
        itemId, sessions, service, memory, settings, scope, playbackEvents, userData, prefetch,
        RelatedTitles(service, CollectionIndex(service, scope, { 0 })), localSubtitles, versionChooser, rewatches,
        TrackOrders { "zh-CN" },
    )

    private val movie = MediaItem(id = "movie", type = MediaType.MOVIE, name = "某部电影", resumePositionMillis = 754_000)

    private fun DetailViewModel.playable() = uiState.value as DetailUiState.Playable
    private fun DetailViewModel.series() = uiState.value as DetailUiState.Series

    // ---- 可播放的条目 ----

    @Test
    fun `没有为这部片子选过时按设置里的首选语言`() = runTest {
        val dual = version("4k", audio = listOf(audio(1), audio(2).copy(language = "eng")), defaultAudio = 1)
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(dual)))
        settings.settings.value = PlaybackSettings(
            languages = LanguagePreference(audio = "en", subtitle = LanguagePreference.SUBTITLES_OFF),
        )
        val viewModel = viewModel("movie")
        assertEquals(2, viewModel.playable().audioIndex)
        assertNull(viewModel.playable().subtitleIndex)
    }

    @Test
    fun `换音轨时自动选的字幕按听得懂的语言重新选，自己选的不动`() = runTest {
        val dual =
            version(
                "4k",
                audio = listOf(audio(1), audio(2).copy(language = "eng")),
                defaultAudio = 1,
                subtitles = listOf(subtitle(3), subtitle(4)),
            )
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(dual)))
        settings.settings.value = PlaybackSettings(languages = LanguagePreference(understood = setOf("en")))
        val viewModel = viewModel("movie")
        val automatic = viewModel.playable().subtitleIndex
        assertEquals(dual.initialSubtitle(), automatic)
        viewModel.selectAudio(2)
        assertNull(viewModel.playable().subtitleIndex)
        assertEquals(PlaybackRequest.SUBTITLES_OFF, viewModel.playRequest(fromStart = true)?.subtitleStreamIndex)
        viewModel.selectAudio(1)
        assertEquals(automatic, viewModel.playable().subtitleIndex)

        viewModel.selectSubtitle(3)
        viewModel.selectAudio(2)
        assertEquals(3, viewModel.playable().subtitleIndex)
    }

    @Test
    fun `清除了记住的选择以后，版本、音轨和字幕都重新自动选`() = runTest {
        val versions = listOf(version("1080p"), version("4k", audio = listOf(audio(7), audio(8)), defaultAudio = 8))
        service.details["movie"] = ServerResult.Success(detail(movie, versions))
        val viewModel = viewModel("movie")
        val automatic = viewModel.playable()
        viewModel.selectVersion(1 - automatic.versionIndex)
        viewModel.selectSubtitle(null)
        assertNull(viewModel.playable().subtitleIndex)

        memory.tracks.clear()
        memory.versions.clear()
        viewModel.chooseTracksAgain()
        assertEquals(automatic, viewModel.playable())
    }

    @Test
    fun `在上面一页清除了记住的版本，回来后重新挑，没清除过的不动`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("1080p"), version("720p"))))
        val shown = MutableStateFlow(true)
        val viewModel = viewModel("movie", shown)
        fun comeBack() {
            shown.value = false
            shown.value = true
        }
        viewModel.selectVersion(1)
        comeBack()
        assertEquals("720p", viewModel.playable().version?.id)
        memory.versions.clear()
        comeBack()
        assertEquals("1080p", viewModel.playable().version?.id)

        // 选了以后还没离开过这一页，就到上面一页清除了
        viewModel.selectVersion(1)
        memory.versions.clear()
        comeBack()
        assertEquals("1080p", viewModel.playable().version?.id)
    }

    @Test
    fun `两个版本看起来一样时，自己选的第二个回来后还是它`() = runTest {
        val twins = listOf(version("a"), version("b")).map { it.copy(name = "同名") }
        service.details["movie"] = ServerResult.Success(detail(movie, twins))
        val shown = MutableStateFlow(true)
        val viewModel = viewModel("movie", shown)
        viewModel.selectVersion(1)
        assertEquals(1, memory.versions.size)
        shown.value = false
        shown.value = true
        assertEquals("b", viewModel.playable().version?.id)
        playbackEvents.onUserDataChanged("movie")
        assertEquals("b", viewModel.playable().version?.id)
    }

    @Test
    fun `音轨和字幕默认用服务器选的`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))
        val state = viewModel("movie").playable()
        assertEquals(2, state.audioIndex)
        assertEquals(4, state.subtitleIndex)
    }

    @Test
    fun `记下了这部剧的偏好就照着选，换版本也照着选`() = runTest {
        val simplified = subtitle(3).copy(title = "简体")
        val versions = listOf(
            // 服务器默认选 4（繁體）
            version("1080p", subtitles = listOf(simplified, subtitle(4).copy(title = "繁體"))),
            version(
                "4k",
                audio = listOf(audio(7), audio(8)),
                subtitles = listOf(subtitle(6).copy(title = "繁體"), subtitle(5).copy(title = "简体")),
            ),
        )
        service.details["movie"] = ServerResult.Success(detail(movie, versions))
        memory.tracks["${testSession.key}/movie"] = TrackPreference(subtitle = simplified.traits())
        val viewModel = viewModel("movie")
        assertEquals(3, viewModel.playable().subtitleIndex)
        // 音轨没记下，用服务器选的
        assertEquals(2, viewModel.playable().audioIndex)
        viewModel.selectVersion(1)
        assertEquals(5, viewModel.playable().subtitleIndex)
    }

    @Test
    fun `默认选能直接播放的版本，选过的按剧记下，选回默认的就不记`() = runTest {
        service.details["movie"] = ServerResult.Success(
            detail(movie, listOf(version("8k"), version("1080p"), version("720p"))),
        )
        val viewModel = viewModel("movie")
        assertEquals("1080p", viewModel.playable().version?.id)
        assertEquals("1080p", viewModel.playRequest(fromStart = true)?.mediaSourceId)

        viewModel.selectVersion(2)
        assertEquals("720p", viewModel("movie").playable().version?.id)
        viewModel.selectVersion(1)
        assertTrue(memory.versions.isEmpty())
    }

    @Test
    fun `量好网速后重新挑版本，自己选过的不动`() = runTest {
        val versions =
            listOf(version("8k"), version("1080p", audio = listOf(audio(7), audio(8)), defaultAudio = 8), version("4k"))
        service.details["movie"] = ServerResult.Success(detail(movie, versions))
        directVersions = setOf("4k")
        val measuring = Job()
        prefetch.measuring = measuring
        val viewModel = viewModel("movie")
        val other = viewModel("movie")
        assertEquals("4k", viewModel.playable().version?.id)
        // 选的正是自动挑的，不会按剧记下
        other.selectVersion(2)

        // 网速只够 1080p
        directVersions = setOf("1080p")
        measuring.complete()
        assertEquals("1080p", viewModel.playable().version?.id)
        assertEquals(8, viewModel.playable().audioIndex)
        assertEquals("4k", other.playable().version?.id)
    }

    @Test
    fun `选的音轨和字幕按剧记下，关闭字幕也记下`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))
        val viewModel = viewModel("movie")
        viewModel.selectAudio(1)
        viewModel.selectSubtitle(null)
        assertEquals(
            TrackPreference(audio(1).traits(), subtitle = subtitle(2).traits(), subtitlesOff = true),
            memory.tracks["${testSession.key}/movie"],
        )
        assertEquals(1, viewModel.playable().audioIndex)
        assertNull(viewModel.playable().subtitleIndex)
        // 再看一次时照着选
        assertNull(viewModel("movie").playable().subtitleIndex)
    }

    @Test
    fun `服务器没选音轨时用文件里标为默认的，再没有就第一条`() {
        assertEquals(
            2,
            version("a", audio = listOf(audio(1), audio(2, isDefault = true)), defaultAudio = null).initialAudio(),
        )
        assertEquals(1, version("b", defaultAudio = null).initialAudio())
        // 服务器给的序号不在这个版本里时不用它
        assertEquals(1, version("c", defaultAudio = 9).initialAudio())
    }

    @Test
    fun `服务器说默认不开字幕就不开`() {
        assertNull(version("a", defaultSubtitle = null).initialSubtitle())
        assertNull(version("b", defaultSubtitle = 9).initialSubtitle())
    }

    @Test
    fun `换版本时没选过的轨道用那个版本的默认，选过的找对应的`() = runTest {
        val other =
            version(
                "1080p",
                audio = listOf(audio(5)),
                subtitles = listOf(subtitle(6)),
                defaultAudio = 5,
                defaultSubtitle = null,
            )
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"), other)))
        val viewModel = viewModel("movie")

        viewModel.selectVersion(1)
        assertEquals(1, viewModel.playable().versionIndex)
        assertEquals(5, viewModel.playable().audioIndex)
        assertNull(viewModel.playable().subtitleIndex)

        // 在 4k 里选了中文字幕，换到 1080p 也选中文字幕（序号不同）
        viewModel.selectVersion(0)
        viewModel.selectSubtitle(3)
        viewModel.selectVersion(1)
        assertEquals(6, viewModel.playable().subtitleIndex)
    }

    @Test
    fun `继续播放从上次的位置开始，带上选中的版本和轨道`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))
        val viewModel = viewModel("movie")
        viewModel.selectAudio(1)

        assertEquals(
            PlaybackRequest(
                itemId = "movie",
                mediaSourceId = "4k",
                startPositionMillis = 754_000,
                audioStreamIndex = 1,
                subtitleStreamIndex = 4,
            ),
            viewModel.playRequest(fromStart = false),
        )
    }

    @Test
    fun `从头播放从零开始，关掉的字幕用约定的值表示`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))
        val viewModel = viewModel("movie")
        viewModel.selectSubtitle(null)

        val request = viewModel.playRequest(fromStart = true)

        assertEquals(0L, request?.startPositionMillis)
        assertEquals(PlaybackRequest.SUBTITLES_OFF, request?.subtitleStreamIndex)
    }

    @Test
    fun `没有可播放版本的条目不能播放`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie))
        assertNull(viewModel("movie").playRequest(fromStart = true))
    }

    @Test
    fun `播放结束后在后台刷新进度，保留选中的轨道`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))
        val viewModel = viewModel("movie")
        viewModel.selectSubtitle(3)

        service.details["movie"] = ServerResult.Success(
            detail(movie.copy(resumePositionMillis = 1_200_000), listOf(version("4k"))),
        )
        playbackEvents.onUserDataChanged("movie")

        val state = viewModel.playable()
        assertEquals(1_200_000L, state.detail.item.resumePositionMillis)
        assertEquals(3, state.subtitleIndex)
        // 新读到的详情也交给播放页用
        assertEquals(listOf("movie", "movie"), prefetch.shown)
    }

    @Test
    fun `播放时换了音轨和字幕，回来后照新的选，没换过的不动`() = runTest {
        val dual = version(
            "4k",
            audio = listOf(audio(1), audio(2).copy(language = "eng")),
            defaultAudio = 1,
            subtitles = listOf(subtitle(3), subtitle(4)),
        )
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(dual)))
        val viewModel = viewModel("movie")
        // 两条字幕一样，只有这一页知道选的是第二条
        viewModel.selectSubtitle(4)
        playbackEvents.onUserDataChanged("movie")
        assertEquals(1 to 4, viewModel.playable().let { it.audioIndex to it.subtitleIndex })

        memory.rememberAudio(testSession, "movie", dual.audioTracks[1].traits())
        memory.rememberSubtitle(testSession, "movie", null)
        playbackEvents.onUserDataChanged("movie")
        assertEquals(2 to null, viewModel.playable().let { it.audioIndex to it.subtitleIndex })
        val request = viewModel.playRequest(fromStart = true)
        assertEquals(2 to PlaybackRequest.SUBTITLES_OFF, request?.let { it.audioStreamIndex to it.subtitleStreamIndex })
    }

    @Test
    fun `关掉自动选的字幕时也记下是哪条，播放时好恢复`() = runTest {
        val subtitled = version("4k", subtitles = listOf(subtitle(3), subtitle(4).copy(language = "eng")))
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(subtitled)))
        val viewModel = viewModel("movie")
        viewModel.selectSubtitle(4)
        memory.tracks.clear()
        viewModel.selectSubtitle(null)
        val remembered = memory.tracks.values.single()
        assertEquals(true, remembered.subtitlesOff)
        assertEquals("eng", remembered.subtitle?.language)
        assertEquals(null, viewModel.playable().subtitleIndex)
    }

    @Test
    fun `不记录的播放里换了音轨，连不上服务器，回来后也照新的选`() = runTest {
        val dual = version("4k", audio = listOf(audio(1), audio(2).copy(language = "eng")), defaultAudio = 1)
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(dual)))
        val shown = MutableStateFlow(true)
        val viewModel = viewModel("movie", shown)
        assertEquals(1, viewModel.playable().audioIndex)

        shown.value = false
        service.details["movie"] = ServerResult.Failure(ServerError.UNREACHABLE)
        memory.rememberAudio(testSession, "movie", dual.audioTracks[1].traits())
        assertEquals(1, viewModel.playable().audioIndex)
        shown.value = true
        assertEquals(2, viewModel.playRequest(fromStart = true)?.audioStreamIndex)
    }

    @Test
    fun `连着按两下收藏、看过都没存上，回到最开始的样子`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))
        val viewModel = viewModel("movie")
        val before = viewModel.playable().detail.item
        val gate = CompletableDeferred<Unit>()
        service.savingGate = gate
        service.userDataResult = ServerResult.Failure(ServerError.UNREACHABLE)
        repeat(2) { viewModel.toggleFavorite() }
        repeat(2) { viewModel.togglePlayed() }
        gate.complete(Unit)
        assertEquals(before, viewModel.playable().detail.item)
        assertTrue(viewModel.actionFailed.value)
    }

    @Test
    fun `显示条目后让播放先准备好`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))
        viewModel("movie")
        assertEquals(listOf("movie"), prefetch.shown)
    }

    @Test
    fun `后台刷新失败时保留原来的内容`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))
        val viewModel = viewModel("movie")

        service.details["movie"] = ServerResult.Failure(ServerError.UNREACHABLE)
        playbackEvents.onUserDataChanged("movie")

        assertEquals(754_000L, viewModel.playable().detail.item.resumePositionMillis)
    }

    // ---- 收藏和看过 ----

    @Test
    fun `收藏后马上显示，存下后在后台刷新`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))
        val viewModel = viewModel("movie")

        // 服务器存下后再读到的是收藏了的
        service.details["movie"] = ServerResult.Success(detail(movie.copy(favorite = true), listOf(version("4k"))))
        viewModel.toggleFavorite()

        assertEquals(listOf("movie" to true), service.favoriteRequests)
        assertTrue(viewModel.playable().detail.item.favorite)
        assertFalse(viewModel.actionFailed.value)
        // 后台刷新过一次
        assertEquals(listOf("movie", "movie"), prefetch.shown)
    }

    @Test
    fun `没存上时改回来并提示`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))
        val viewModel = viewModel("movie")
        service.userDataResult = ServerResult.Failure(ServerError.UNREACHABLE)

        viewModel.toggleFavorite()

        assertFalse(viewModel.playable().detail.item.favorite)
        assertTrue(viewModel.actionFailed.value)
    }

    @Test
    fun `标记为看过时进度一起清掉`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))
        val viewModel = viewModel("movie")
        service.details["movie"] = ServerResult.Success(
            detail(movie.copy(played = true, resumePositionMillis = null), listOf(version("4k"))),
        )

        viewModel.togglePlayed()

        assertEquals(listOf("movie" to true), service.playedRequests)
        val item = viewModel.playable().detail.item
        assertTrue(item.played)
        assertNull(item.resumePositionMillis)
        assertEquals(0L, viewModel.playRequest(fromStart = false)?.startPositionMillis)
    }

    @Test
    fun `剧集标记一季看过后刷新各季、单集和主按钮`() = runTest {
        service.details["series"] = ServerResult.Success(detail(series))
        service.seasons = ServerResult.Success(listOf(season("s1", 1), season("s2", 2)))
        service.nextUp = ServerResult.Success(episode("e1", seasonId = "s1"))
        service.episodes["s1"] = ServerResult.Success(listOf(episode("e1", "s1"), episode("e2", "s1")))
        val viewModel = viewModel("series")

        service.seasons = ServerResult.Success(listOf(season("s1", 1).copy(played = true), season("s2", 2)))
        service.nextUp = ServerResult.Success(episode("e3", seasonId = "s2"))
        val played = listOf(episode("e1", "s1").copy(played = true), episode("e2", "s1").copy(played = true))
        service.episodes["s1"] = ServerResult.Success(played)
        viewModel.setPlayed("s1", played = true)

        assertEquals(listOf("s1" to true), service.playedRequests)
        val state = viewModel.series()
        assertTrue(state.seasons.first().played)
        assertEquals(EpisodeList.Loaded(played), state.episodes)
        assertEquals("e3", state.playTarget?.id)
        assertEquals("s1", state.selectedSeasonId)
    }

    @Test
    fun `剧集标记为没看过、没有接下来的一集时，主按钮播放选中那季的第一集`() = runTest {
        service.details["series"] = ServerResult.Success(detail(series))
        service.seasons = ServerResult.Success(listOf(season("s1", 1)))
        service.nextUp = ServerResult.Success(episode("e2", seasonId = "s1"))
        service.episodes["s1"] = ServerResult.Success(listOf(episode("e1", "s1"), episode("e2", "s1")))
        val viewModel = viewModel("series")

        service.nextUp = ServerResult.Success(null)
        viewModel.setPlayed("series", played = false)

        assertEquals(listOf("series" to false), service.playedRequests)
        assertEquals("e1", viewModel.series().playTarget?.id)
    }

    // ---- 所属合集和更多类似 ----

    @Test
    fun `电影显示所在合集里的其他电影和相似条目，单集不显示`() = runTest {
        val collection = MediaItem(id = "c1", type = MediaType.FOLDER, name = "某系列")
        val sequel = MediaItem(id = "movie2", type = MediaType.MOVIE, name = "续集")
        service.collections = ServerResult.Success(
            listOf(collection, MediaItem(id = "c2", type = MediaType.FOLDER, name = "别的系列")),
        )
        service.collectionContents["c1"] = ServerResult.Success(listOf("movie", "movie2"))
        service.collectionContents["c2"] = ServerResult.Success(listOf("other"))
        service.itemsById["movie2"] = sequel
        val folder = MediaItem(id = "f1", type = MediaType.FOLDER, name = "文件夹")
        val similarMovie = MediaItem(id = "m9", type = MediaType.MOVIE, name = "相似的电影")
        service.similar["movie"] = ServerResult.Success(listOf(similarMovie, folder))
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))

        val related = viewModel("movie").related.value

        assertEquals(listOf(CollectionRow(collection, listOf(sequel))), related.collections)
        assertEquals(listOf(similarMovie), related.similar)

        val episode = MediaItem(id = "e1", type = MediaType.EPISODE, name = "第 1 集", seriesId = "series")
        service.details["e1"] = ServerResult.Success(detail(episode, listOf(version("v"))))
        service.similar["e1"] = ServerResult.Success(listOf(similarMovie))
        assertEquals(RelatedItems(), viewModel("e1").related.value)
    }

    @Test
    fun `别处引起的刷新只更新相似条目的状态，不换一批`() = runTest {
        fun similar(id: String) = MediaItem(id = id, type = MediaType.MOVIE, name = id)
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))
        service.similar["movie"] = ServerResult.Success(listOf(similar("m1"), similar("m2")))
        val viewModel = viewModel("movie")

        service.similar["movie"] = ServerResult.Success(listOf(similar("m3")))
        service.itemsById += mapOf("m1" to similar("m1").copy(played = true), "m2" to similar("m2"))
        playbackEvents.onServerChanged()
        assertEquals(listOf("m1" to true, "m2" to false), viewModel.related.value.similar.map { it.id to it.played })

        playbackEvents.onUserDataChanged("movie")
        assertEquals(listOf("m3"), viewModel.related.value.similar.map { it.id })
    }

    @Test
    fun `列出预告片和花絮，点了直接播放，看过一半的接着播`() = runTest {
        val trailer = MediaItem(id = "t1", type = MediaType.VIDEO, name = "预告片")
        val featurette = MediaItem(id = "f1", type = MediaType.VIDEO, name = "幕后花絮", resumePositionMillis = 90_000L)
        service.extras["movie"] = ServerResult.Success(listOf(trailer, featurette))
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))

        val viewModel = viewModel("movie")

        assertEquals(listOf(trailer, featurette), viewModel.related.value.extras)
        assertEquals(PlaybackRequest(itemId = "t1"), viewModel.extraPlayRequest(trailer))
        assertEquals(
            PlaybackRequest(itemId = "f1", startPositionMillis = 90_000L),
            viewModel.extraPlayRequest(featurette),
        )
    }

    @Test
    fun `合集只有它自己时不显示这一行，合集读不到时也照常显示详情`() = runTest {
        service.collections = ServerResult.Success(listOf(MediaItem(id = "c1", type = MediaType.FOLDER, name = "只有一部")))
        service.collectionContents["c1"] = ServerResult.Success(listOf("movie"))
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))
        assertTrue(viewModel("movie").related.value.collections.isEmpty())

        service.collections = ServerResult.Failure(ServerError.UNREACHABLE)
        val viewModel = DetailViewModel(
            "movie", sessions, service, memory, settings, scope, playbackEvents, userData, prefetch,
            RelatedTitles(service, CollectionIndex(service, scope, { 0 })), localSubtitles, versionChooser, rewatches,
            TrackOrders { "zh-CN" },
        )
        assertEquals(754_000L, viewModel.playable().detail.item.resumePositionMillis)
        assertTrue(viewModel.related.value.collections.isEmpty())
    }

    @Test
    fun `合集还没读完时先显示更多类似`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))
        service.similar["movie"] = ServerResult.Success(
            listOf(MediaItem(id = "m2", type = MediaType.MOVIE, name = "另一部")),
        )
        service.collections = ServerResult.Success(listOf(MediaItem(id = "c1", type = MediaType.FOLDER, name = "系列")))
        service.collectionContents["c1"] = ServerResult.Success(listOf("movie", "m3"))
        service.itemsById["m3"] = MediaItem(id = "m3", type = MediaType.MOVIE, name = "第三部")
        val gate = CompletableDeferred<Unit>().also { service.collectionsGate = it }

        val viewModel = viewModel("movie")
        assertEquals(listOf("m2"), viewModel.related.value.similar.map { it.id })
        assertTrue(viewModel.related.value.collections.isEmpty())

        gate.complete(Unit)
        assertEquals(listOf("m3"), viewModel.related.value.collections.single().items.map { it.id })
        assertEquals(listOf("m2"), viewModel.related.value.similar.map { it.id })
    }

    @Test
    fun `从手机传来的字幕列在字幕里，默认选上次用的那条`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie, listOf(version("4k"))))
        val item = SubtitleItem(sessions.activeSession.first()!!.server.id, "movie")
        val file = File(folder.root, "upload.tmp").apply { writeText("1\n00:00:01,000 --> 00:00:02,000\n你好\n") }
        localSubtitles.import(item, "传来的.srt", file)
        val index = localSubtitles.load(item).files.single().trackIndex

        val viewModel = viewModel("movie")
        assertEquals(index, viewModel.playable().subtitleIndex)
        assertEquals("传来的", viewModel.playable().version!!.subtitleTracks.last().title)
        assertEquals(index, viewModel.playRequest(fromStart = true)!!.subtitleStreamIndex)

        // 换成片子自己的字幕：下次打开也不用传来的
        viewModel.selectSubtitle(null)
        assertNull(viewModel("movie").playable().subtitleIndex)
        // 按集记，不影响这部剧其他集
        viewModel.selectSubtitle(index)
        assertEquals(index, viewModel("movie").playable().subtitleIndex)
    }

    // ---- 剧集 ----

    private val series = MediaItem(id = "series", type = MediaType.SERIES, name = "某部剧")

    @Test
    fun `剧集默认选中接下来该看的那一集所在的季`() = runTest {
        service.details["series"] = ServerResult.Success(detail(series))
        service.seasons = ServerResult.Success(listOf(season("s0", 0), season("s1", 1), season("s2", 2)))
        service.nextUp = ServerResult.Success(episode("e5", seasonId = "s2", resume = 60_000))
        service.episodes["s2"] = ServerResult.Success(listOf(episode("e4", "s2"), episode("e5", "s2")))

        val viewModel = viewModel("series")

        val state = viewModel.series()
        assertEquals("s2", state.selectedSeasonId)
        assertEquals(EpisodeList.Loaded(listOf(episode("e4", "s2"), episode("e5", "s2"))), state.episodes)
        assertEquals(
            PlaybackRequest(itemId = "e5", startPositionMillis = 60_000),
            viewModel.seriesPlayRequest(),
        )
    }

    @Test
    fun `看完一集后主按钮换到下一集，季不跟着跳`() = runTest {
        service.details["series"] = ServerResult.Success(detail(series))
        service.seasons = ServerResult.Success(listOf(season("s1", 1), season("s2", 2)))
        service.nextUp = ServerResult.Success(episode("e1", seasonId = "s1"))
        service.episodes["s1"] = ServerResult.Success(listOf(episode("e1", "s1"), episode("e2", "s1")))
        val viewModel = viewModel("series")

        service.nextUp = ServerResult.Success(episode("e3", seasonId = "s2"))
        service.episodes["s1"] = ServerResult.Success(listOf(episode("e1", "s1", resume = 30_000), episode("e2", "s1")))
        playbackEvents.onUserDataChanged("e1")

        val state = viewModel.series()
        assertEquals("e3", state.playTarget?.id)
        assertEquals("s1", state.selectedSeasonId)
        assertEquals(
            EpisodeList.Loaded(listOf(episode("e1", "s1", resume = 30_000), episode("e2", "s1"))),
            state.episodes,
        )
    }

    @Test
    fun `没看过的剧从第一个正片季开始，主按钮播放第一集`() = runTest {
        service.details["series"] = ServerResult.Success(detail(series))
        service.seasons = ServerResult.Success(listOf(season("s0", 0), season("s1", 1)))
        service.episodes["s1"] = ServerResult.Success(listOf(episode("e1", "s1"), episode("e2", "s1")))

        val state = viewModel("series").series()

        assertEquals("s1", state.selectedSeasonId)
        assertEquals("e1", state.playTarget?.id)
        // 特别篇排到正片季后面
        assertEquals(listOf("s1", "s0"), state.seasons.map { it.id })
        // 剧集页的主按钮会播放某一集，也先准备好
        assertEquals(listOf("series"), prefetch.shown)
    }

    @Test
    fun `从某一季进来时显示所属剧集并选中这一季`() = runTest {
        service.details["s2"] = ServerResult.Success(detail(season("s2", 2)))
        service.details["series"] = ServerResult.Success(detail(series))
        service.seasons = ServerResult.Success(listOf(season("s1", 1), season("s2", 2)))
        service.nextUp = ServerResult.Success(episode("e1", seasonId = "s1"))

        val state = viewModel("s2").series()

        assertEquals("series", state.detail.item.id)
        assertEquals("s2", state.selectedSeasonId)
    }

    @Test
    fun `换季时加载那一季的单集，主按钮不跟着变`() = runTest {
        service.details["series"] = ServerResult.Success(detail(series))
        service.seasons = ServerResult.Success(listOf(season("s1", 1), season("s2", 2)))
        service.episodes["s1"] = ServerResult.Success(listOf(episode("e1", "s1")))
        service.episodes["s2"] = ServerResult.Success(listOf(episode("e9", "s2")))
        val viewModel = viewModel("series")

        viewModel.selectSeason("s2")

        val state = viewModel.series()
        assertEquals(EpisodeList.Loaded(listOf(episode("e9", "s2"))), state.episodes)
        assertEquals("e1", state.playTarget?.id)
        assertEquals(listOf("s1", "s2"), service.episodesRequested)
    }

    @Test
    fun `一季读取失败时只有那一部分显示失败，重试后恢复`() = runTest {
        service.details["series"] = ServerResult.Success(detail(series))
        service.seasons = ServerResult.Success(listOf(season("s1", 1)))
        service.episodes["s1"] = ServerResult.Failure(ServerError.UNREACHABLE)
        val viewModel = viewModel("series")
        assertEquals(EpisodeList.Failed, viewModel.series().episodes)

        service.episodes["s1"] = ServerResult.Success(listOf(episode("e1", "s1")))
        viewModel.retryEpisodes()

        assertEquals(EpisodeList.Loaded(listOf(episode("e1", "s1"))), viewModel.series().episodes)
    }

    @Test
    fun `单集还在读时被后台刷新打断，又没读到，显示失败可以重试，不一直转圈`() = runTest {
        service.details["series"] = ServerResult.Success(detail(series))
        service.seasons = ServerResult.Success(listOf(season("s1", 1)))
        val slow = CompletableDeferred<Unit>()
        service.episodesGate = slow
        val viewModel = viewModel("series")
        assertEquals(EpisodeList.Loading, viewModel.series().episodes)

        service.episodesGate = null
        service.episodes["s1"] = ServerResult.Failure(ServerError.UNREACHABLE)
        playbackEvents.onUserDataChanged("series")
        assertEquals(EpisodeList.Failed, viewModel.series().episodes)
    }

    // ---- 重看 ----

    private fun watched(id: String, seasonId: String, number: Int) =
        episode(id, seasonId).copy(episodeNumber = number, played = true)

    private fun watchedSeries() {
        service.details["series"] = ServerResult.Success(detail(series.copy(played = true)))
        service.seasons = ServerResult.Success(listOf(season("s1", 1).copy(played = true)))
        service.episodes["s1"] = ServerResult.Success(listOf(watched("e1", "s1", 1), watched("e2", "s1", 2)))
        listOf(watched("e1", "s1", 1), watched("e2", "s1", 2)).forEach { service.itemsById[it.id] = it }
    }

    @Test
    fun `看过的剧可以重看，从第一集开始，主按钮接着重看`() = runTest {
        watchedSeries()
        val viewModel = viewModel("series")
        assertTrue(viewModel.series().canRewatch)
        assertNull(viewModel.series().rewatch)

        assertEquals(PlaybackRequest(itemId = "e1"), viewModel.startRewatch())
        assertEquals("e1", viewModel.series().rewatch?.next?.id)

        // 第一集看完了
        service.nextEpisodes["e1"] = ServerResult.Success(watched("e2", "s1", 2))
        rewatches.played(testSession, watched("e1", "s1", 1), finished = true)
        playbackEvents.onUserDataChanged("e1")
        assertEquals("e2", viewModel.series().mainEpisode?.id)
        assertEquals(PlaybackRequest(itemId = "e2"), viewModel.seriesPlayRequest())
        // 标记没有动过
        assertTrue(service.playedRequests.isEmpty())
    }

    @Test
    fun `打开正在重看的剧时选中重看到的那一季`() = runTest {
        watchedSeries()
        service.seasons = ServerResult.Success(listOf(season("s1", 1), season("s2", 2)))
        service.itemsById["e9"] = watched("e9", "s2", 9)
        rewatchStore.accounts.value = mapOf(
            testSession.key to listOf(Rewatch("series", "e9", 2, 9, finished = false, watchedAtMillis = 0)),
        )

        val state = viewModel("series").series()

        assertEquals("s2", state.selectedSeasonId)
        assertEquals("e9", state.mainEpisode?.id)
    }

    @Test
    fun `停止重看后主按钮恢复原来的`() = runTest {
        watchedSeries()
        val viewModel = viewModel("series")
        viewModel.startRewatch()

        viewModel.stopRewatch()

        assertNull(viewModel.series().rewatch)
        assertTrue(rewatchStore.accounts.value.getValue(testSession.key).isEmpty())
    }

    @Test
    fun `第一集读不到时不开始重看`() = runTest {
        watchedSeries()
        val viewModel = viewModel("series")
        service.episodes["s1"] = ServerResult.Failure(ServerError.UNREACHABLE)

        assertNull(viewModel.startRewatch())
        assertNull(viewModel.series().rewatch)
    }

    // ---- 缺失的单集 ----

    private fun missingEpisode(id: String, season: Int, number: Int) = MissingEpisode(
        MediaItem(
            id = id,
            type = MediaType.EPISODE,
            name = "",
            seriesId = "series",
            seasonNumber = season,
            episodeNumber = number,
        ),
        seasonName = null,
        airDate = null,
    )

    private fun seriesWithMissing() {
        service.details["series"] = ServerResult.Success(detail(series))
        service.seasons = ServerResult.Success(listOf(season("s1", 1)))
        service.episodes["s1"] = ServerResult.Success(listOf(episode("e2", "s1")))
        service.missing = ServerResult.Success(listOf(missingEpisode("m1", 1, 0), missingEpisode("m2", 2, 1)))
    }

    @Test
    fun `没打开显示缺失的单集时不去问服务器`() = runTest {
        seriesWithMissing()

        val state = viewModel("series").series()

        assertEquals(0, service.missingRequests)
        assertEquals(state.seasons, state.shownSeasons)
        assertTrue(state.missing.inSeason("s1").isEmpty())
    }

    @Test
    fun `缺失的单集单独列出，主按钮不会播放它们`() = runTest {
        settings.settings.value = PlaybackSettings(showMissingEpisodes = true)
        seriesWithMissing()

        val viewModel = viewModel("series")

        val state = viewModel.series()
        assertEquals(EpisodeList.Loaded(listOf(episode("e2", "s1"))), state.episodes)
        assertEquals(listOf("m1"), state.missing.inSeason("s1").map { it.item.id })
        assertEquals("e2", state.playTarget?.id)
        assertEquals(listOf("s1"), state.seasons.map { it.id })
        assertEquals(listOf(1, 2), state.shownSeasons.map { it.seasonNumber })
    }

    @Test
    fun `只有缺失单集的季不向服务器要单集，后台刷新后还在这一季`() = runTest {
        settings.settings.value = PlaybackSettings(showMissingEpisodes = true)
        seriesWithMissing()
        val viewModel = viewModel("series")

        viewModel.selectSeason(viewModel.series().shownSeasons.last().id)
        playbackEvents.onUserDataChanged("series")

        val state = viewModel.series()
        assertEquals(state.shownSeasons.last().id, state.selectedSeasonId)
        assertEquals(EpisodeList.Loaded(emptyList()), state.episodes)
        assertEquals(listOf("m2"), state.missing.inSeason(state.selectedSeasonId).map { it.item.id })
        assertEquals("e2", state.playTarget?.id)
        assertEquals(listOf("s1"), service.episodesRequested)
    }

    @Test
    fun `一集文件都没有的剧打开就列出缺失的集，没有东西可播放`() = runTest {
        settings.settings.value = PlaybackSettings(showMissingEpisodes = true)
        seriesWithMissing()
        service.seasons = ServerResult.Success(emptyList())

        val state = viewModel("series").series()

        assertEquals(state.shownSeasons.first().id, state.selectedSeasonId)
        assertEquals(EpisodeList.Loaded(emptyList()), state.episodes)
        assertNull(state.playTarget)
    }

    @Test
    fun `读不到缺失的单集时页面照常显示，也不退出登录`() = runTest {
        settings.settings.value = PlaybackSettings(showMissingEpisodes = true)
        seriesWithMissing()
        service.missing = ServerResult.Failure(ServerError.SESSION_EXPIRED)

        val state = viewModel("series").series()

        assertEquals("e2", state.playTarget?.id)
        assertEquals(state.seasons, state.shownSeasons)
        assertTrue(sessions.active != null)
    }

    // ---- 简介 ----

    @Test
    fun `焦点在哪一季、哪一集上就显示谁的简介，没写的往上找`() {
        val first = season("s1", 1).copy(overview = "第一季")
        val second = season("s2", 2)
        val state = DetailUiState.Series(
            detail = detail(series).copy(overview = "整部剧"),
            seasons = listOf(first, second),
            selectedSeasonId = "s1",
            episodes = EpisodeList.Loading,
            playTarget = null,
        )
        val episode = episode("e1", "s1")

        assertEquals("整部剧", state.shownOverview(episode = null, season = null))
        assertEquals("第一季", state.shownOverview(episode = null, season = first))
        assertEquals("整部剧", state.shownOverview(episode = null, season = second))
        assertEquals("这一集", state.shownOverview(episode.copy(overview = "这一集"), season = null))
        assertEquals("第一季", state.shownOverview(episode, season = null))
        // 只有一季时没有季可选，它的简介哪里都不显示
        assertEquals("整部剧", state.copy(seasons = listOf(first)).shownOverview(episode, season = null))
        // 整部剧没有写时一直显示选中的这一季的，焦点移到简介上才不会变空
        val noOverview = state.copy(detail = state.detail.copy(overview = null))
        assertEquals("第一季", noOverview.shownOverview(episode = null, season = null))
    }

    @Test
    fun `完整的简介里除了整部剧的，还有选中的这一季自己的`() {
        val first = season("s1", 1).copy(overview = "第一季")
        val second = season("s2", 2).copy(overview = "整部剧")
        val state = DetailUiState.Series(
            detail = detail(series).copy(overview = "整部剧"),
            seasons = listOf(first, second),
            selectedSeasonId = "s1",
            episodes = EpisodeList.Loading,
            playTarget = null,
        )

        assertEquals(listOf(OverviewPart(null, "整部剧"), OverviewPart(first.name, "第一季")), state.overviewParts())
        // 服务器常把整部剧的简介原样填给某一季，不写两遍
        assertEquals(listOf(OverviewPart(null, "整部剧")), state.copy(selectedSeasonId = "s2").overviewParts())
        assertEquals(
            emptyList<OverviewPart>(),
            state.copy(detail = detail(series), seasons = emptyList()).overviewParts(),
        )
    }

    // ---- 失败 ----

    @Test
    fun `条目不存在时显示错误，重试成功后显示内容`() = runTest {
        val viewModel = viewModel("movie")
        assertEquals(DetailUiState.Error(ServerError.ITEM_NOT_FOUND), viewModel.uiState.value)

        service.details["movie"] = ServerResult.Success(detail(movie))
        viewModel.retry()
        assertEquals("movie", viewModel.playable().detail.item.id)
    }

    @Test
    fun `令牌失效时删掉本地会话`() = runTest {
        service.details["movie"] = ServerResult.Failure(ServerError.SESSION_EXPIRED)
        viewModel("movie")
        assertNull(sessions.active)
    }

    @Test
    fun `不知道属于哪部剧的一季显示错误`() = runTest {
        service.details["s2"] = ServerResult.Success(detail(season("s2", 2).copy(seriesId = null)))
        assertEquals(DetailUiState.Error(ServerError.UNKNOWN), viewModel("s2").uiState.value)
    }

    @Test
    fun `令牌失效而没存上时不提示，马上要回到登录页了`() = runTest {
        service.details["movie"] = ServerResult.Success(detail(movie))
        val viewModel = viewModel("movie")
        service.userDataResult = ServerResult.Failure(ServerError.SESSION_EXPIRED)
        viewModel.toggleFavorite()
        assertFalse(viewModel.actionFailed.value)
    }

    @Test
    fun `剧集在后台刷新时令牌失效也删掉本地会话`() = runTest {
        service.details["series"] = ServerResult.Success(detail(series))
        service.seasons = ServerResult.Success(listOf(season("s1", 1)))
        viewModel("series")
        service.seasons = ServerResult.Failure(ServerError.SESSION_EXPIRED)
        playbackEvents.onUserDataChanged("series")
        assertNull(sessions.active)
    }

    @Test
    fun `读取单集时令牌失效也删掉本地会话`() = runTest {
        service.details["series"] = ServerResult.Success(detail(series))
        service.seasons = ServerResult.Success(listOf(season("s1", 1)))
        service.episodes["s1"] = ServerResult.Failure(ServerError.SESSION_EXPIRED)
        viewModel("series")
        assertNull(sessions.active)
    }
}
