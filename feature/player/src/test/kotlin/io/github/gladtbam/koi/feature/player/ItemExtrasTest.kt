package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.RepeatedSound
import io.github.gladtbam.koi.core.model.SegmentType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TrickplayInfo
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.player.engine.EpisodeSound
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
class ItemExtrasTest {
    private val stage = stage()
    private var segments: ServerResult<List<MediaSegment>> = ServerResult.Success(emptyList())
    private var trickplay = CompletableDeferred<List<TrickplayInfo>>()
    private var segmentRequests = 0
    private val service = object : PlaybackService by unused() {
        override suspend fun mediaSegments(session: Session, itemId: String): ServerResult<List<MediaSegment>> {
            segmentRequests++
            return segments
        }

        override suspend fun trickplay(session: Session, itemId: String) = ServerResult.Success(trickplay.await())
    }
    private var season: ServerResult<List<MediaItem>> = ServerResult.Success(listOf(episode("e1"), episode("e2")))
    private val library = object : MediaLibraryService by unused() {
        override suspend fun episodes(session: Session, seriesId: String, seasonId: String) = season
    }
    private val thumbnails =
        TrickplayInfo(
            width = 320,
            height = 180,
            tileWidth = 10,
            tileHeight = 10,
            thumbnailCount = 100,
            intervalMillis = 10_000,
        )
    private val intro = MediaSegment(SegmentType.INTRO, 0, 90_000)
    private val item = episode("e1").copy(seasonId = "s1", runTimeMillis = 1_400_000)

    private fun TestScope.extras() = ItemExtras(stage, backgroundScope, service, library)

    @Test
    fun `服务器标了片段就换成服务器的`() = runTest {
        segments = ServerResult.Success(listOf(intro))
        extras().load(testSession, itemDetail(item))
        runCurrent()
        assertEquals(listOf(intro), stage.ready?.skipSegments)
    }

    @Test
    fun `服务器只标了片头时留着听出来的片尾，两种都标了就不用再听`() = runTest {
        val outro = MediaSegment(SegmentType.OUTRO, 1_300_000, 1_390_000)
        val heard = HeardEpisode(EpisodeSound(1_400_000) {})
        heard.segments[outro] = RepeatedSound(IntArray(160) { it + 1 })
        heard.segments[MediaSegment(SegmentType.INTRO, 60_000, 150_000)] = RepeatedSound(IntArray(160) { it + 2 })
        stage.playing!!.heard = heard
        segments = ServerResult.Success(listOf(intro))
        extras().load(testSession, itemDetail(item))
        runCurrent()
        assertEquals(listOf(intro, outro), stage.ready?.skipSegments)
        assertTrue(heard.sound.listening)

        val ending = MediaSegment(SegmentType.OUTRO, 1_290_000, 1_380_000)
        segments = ServerResult.Success(listOf(intro, ending))
        extras().load(testSession, itemDetail(item))
        runCurrent()
        assertEquals(listOf(intro, ending), stage.ready?.skipSegments)
        assertFalse(heard.sound.listening)
    }

    @Test
    fun `服务器没标、取不到时，用章节名推断的还在`() = runTest {
        stage.update { it.copy(skipSegments = listOf(intro)) }
        extras().load(testSession, itemDetail(item))
        runCurrent()
        segments = ServerResult.Failure(ServerError.UNREACHABLE)
        extras().load(testSession, itemDetail(item))
        runCurrent()
        assertEquals(listOf(intro), stage.ready?.skipSegments)
    }

    @Test
    fun `详情里带着片段时不再问服务器`() = runTest {
        extras().load(
            testSession,
            itemDetail(item).copy(segments = listOf(intro), chapters = listOf(Chapter(startMillis = 0, name = "OP"))),
        )
        runCurrent()
        assertEquals(0, segmentRequests)
        assertEquals(listOf(intro), stage.ready?.skipSegments)
    }

    @Test
    fun `缩略图晚到时，已经换了集就不显示`() = runTest {
        val extras = extras()
        extras.loadThumbnails(testSession, "e1", mediaVersion().copy(trickplay = null))
        assertNull(extras.trickplay)
        stage.show(PlayerUiState.Ready(item = episode("e2")))
        trickplay.complete(listOf(thumbnails))
        runCurrent()
        assertNull(stage.ready?.trickplay)
    }

    @Test
    fun `版本里带着缩略图时直接用，换集后清掉上一集的`() = runTest {
        val extras = extras()
        extras.loadThumbnails(testSession, "e1", mediaVersion().copy(trickplay = listOf(thumbnails)))
        assertEquals(thumbnails, extras.trickplay)
        extras.loadThumbnails(testSession, "e2", mediaVersion().copy(trickplay = emptyList()))
        assertNull(extras.trickplay)
        assertNull(extras.thumbnail(0))
    }

    @Test
    fun `界面还没显示时就问到了的缩略图，显示时能取到`() = runTest {
        val extras = extras()
        extras.loadThumbnails(testSession, "e1", mediaVersion().copy(trickplay = null))
        trickplay.complete(listOf(thumbnails))
        runCurrent()
        assertEquals(thumbnails, extras.trickplay)
    }

    @Test
    fun `本季剧集读到后显示，电影没有`() = runTest {
        extras().load(testSession, itemDetail(item))
        runCurrent()
        assertEquals(listOf("e1", "e2"), stage.ready?.seasonEpisodes?.map { it.id })
        stage.show(PlayerUiState.Ready(item = movie("m1")))
        extras().load(testSession, itemDetail(movie("m1")))
        runCurrent()
        assertEquals(emptyList<MediaItem>(), stage.ready?.seasonEpisodes)
    }
}
