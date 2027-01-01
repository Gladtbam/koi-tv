package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.FontRulesRepository
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.RecentBandwidth
import io.github.gladtbam.koi.core.data.TrackOrders
import io.github.gladtbam.koi.core.data.VersionChooser
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.subtitles.SubtitleImport
import io.github.gladtbam.koi.core.data.subtitles.SubtitleItem
import io.github.gladtbam.koi.core.data.subtitles.withLocalSubtitles
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.model.FilmPart
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlayingClock
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.VersionSupport
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.testing.FakePlaybackMemoryRepository
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.forServers
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import java.time.Instant
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ItemPreparerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val library = object : MediaLibraryService by unused() {
        var parts: ServerResult<List<FilmPart>> = ServerResult.Success(emptyList())
        var asked = 0

        override suspend fun additionalParts(session: Session, itemId: String): ServerResult<List<FilmPart>> {
            asked++
            return parts
        }
    }
    private val memory = FakePlaybackMemoryRepository()
    private val settings = FakePlaybackSettingsRepository(PlaybackSettings(playingClock = PlayingClock.ALWAYS))
    private val uploaded by lazy { LocalSubtitles(folder.newFolder(), io = EmptyCoroutineContext) }
    private val rules = SubstituteRules(fonts = mapOf("a" to "b"))
    private val stage = stage()

    private val preparer by lazy {
        ItemPreparer(
            library,
            VersionChooser(
                memory,
                settings.forServers(),
                { _, _, _ -> VersionSupport(direct = true, reencodes = false, losesHdr = false) },
                RecentBandwidth { null },
            ),
            uploaded,
            settings.forServers(),
            memory,
            object : FontRulesRepository by unused() {
                override val rules = flowOf(this@ItemPreparerTest.rules)
            },
            TrackOrders { "zh-CN" },
        )
    }

    private val version =
        mediaVersion(listOf(audioTrack(1, "jpn"), audioTrack(2, "eng")), listOf(subtitleTrack(3, "chi")))

    private suspend fun TestScope.prepare(
        detail: ItemDetail,
        request: PlaybackRequest = PlaybackRequest("e1"),
        previous: PlayingItem? = null,
    ) = preparer.prepare(
        testSession,
        detail,
        request,
        PlayPlans(stage, this, settings.forServers(), memory, RecentBandwidth { null }, { null }, {}),
        TrackChoices(memory, uploaded, this),
        previous,
    )

    @Test
    fun `指定了版本就放它，没有能播的版本时返回 null`() = runTest {
        val other = version.copy(id = "4k")
        val detail = itemDetail(episode("e1")).copy(versions = listOf(version, other))
        assertEquals("4k", prepare(detail, PlaybackRequest("e1", mediaSourceId = "4k"))?.playing?.version?.id)
        assertNull(prepare(detail.copy(versions = emptyList())))
    }

    @Test
    fun `手机传来的字幕按电视上存着的加，不用详情页带来的`() = runTest {
        val file = folder.newFile().apply { writeText("1\n00:00:01,000 --> 00:00:02,000\n你好\n") }
        val added =
            (uploaded.import(SubtitleItem(testSession.server.id, "e1"), "a.srt", file) as SubtitleImport.Added).subtitle
        val stale = version.withLocalSubtitles(listOf(added.copy(id = added.id + 1)))
        val item = prepare(itemDetail(episode("e1"), stale))!!
        assertEquals(listOf(added), item.playing.localSubtitles.files)
        assertEquals(
            listOf(3, added.trackIndex),
            item.playing.version.subtitleTracks.map { it.index }.sortedDescending(),
        )
        assertEquals(rules, item.substituteRules)
        assertEquals(
            listOf(added),
            item.startingState(itemDetail(episode("e1"), stale), PlaybackRequest("e1")).localSubtitles,
        )
    }

    @Test
    fun `同一部剧里换集时照上一集的，换了剧就读记住的`() = runTest {
        memory.decodings["${testSession.key}/other"] = VideoDecoding.SOFTWARE
        val previous = playing(episode("e1")).apply {
            pictureSize = PictureSize.STRETCH
            volumeBoostDb = 6
        }
        val next = prepare(itemDetail(episode("e2"), version), PlaybackRequest("e2"), previous)!!.playing
        assertEquals(PictureSize.STRETCH to 6, next.pictureSize to next.volumeBoostDb)

        val other = episode("x1").copy(seriesId = "other")
        val changed = prepare(itemDetail(other, version), PlaybackRequest("x1"), previous)!!.playing
        assertEquals(PictureSize.ORIGINAL to 0, changed.pictureSize to changed.volumeBoostDb)
        assertEquals(VideoDecoding.SOFTWARE, changed.videoDecoding)
    }

    @Test
    fun `刚开始播放时的界面状态来自条目、设置和这次的请求`() = runTest {
        val detail = itemDetail(episode("e1"), version).copy(overview = "  \n")
        val state = prepare(detail)!!.startingState(detail, PlaybackRequest("e1", recorded = false))
        assertNull(state.overview)
        assertEquals(false, state.recorded)
        assertEquals(PlayingClock.ALWAYS, state.playingClock)
        assertEquals(version, state.version)
    }

    // ---- 分段影片 ----

    private val film = itemDetail(movie("m"), version).copy(partCount = 2, lastPlayed = Instant.ofEpochSecond(10))
    private val second =
        FilmPart("m2", runTimeMillis = 60_000, resumePositionMillis = 5_000, lastPlayed = Instant.ofEpochSecond(20))

    private suspend fun find(detail: ItemDetail, request: PlaybackRequest, inGroup: Boolean = false) =
        preparer.findParts(stage, testSession, detail, request, inGroup)

    @Test
    fun `上次看到了后面的某一段时从那段接着放，之后不再问服务器`() = runTest {
        library.parts = ServerResult.Success(listOf(second))
        val resumed = find(film, PlaybackRequest("m", startPositionMillis = 1_000))
        assertEquals("m2" to 5_000L, resumed.itemId to resumed.startPositionMillis)
        assertEquals("m2", stage.filmParts?.next("m")?.id)
        assertEquals(resumed, find(itemDetail(movie("m2")), resumed))
        assertEquals(1, library.asked)
    }

    @Test
    fun `一起看、不分段、读不到时放要的那一段`() = runTest {
        library.parts = ServerResult.Success(listOf(second))
        val request = PlaybackRequest("m", startPositionMillis = 1_000)
        // 一起看时照组的来，但要知道后面还有：放完第一段不能报成整部片看完了
        assertEquals(request, find(film, request, inGroup = true))
        assertEquals(53_400L, stage.filmParts?.reportedPosition("m", 60_000, 60_000))

        find(film, request)
        assertEquals("e1", find(itemDetail(episode("e1")), PlaybackRequest("e1")).itemId)
        assertNull(stage.filmParts)

        library.parts = ServerResult.Failure(ServerError.UNREACHABLE)
        assertEquals(request, find(film, request))
        assertNull(stage.filmParts)
    }
}
