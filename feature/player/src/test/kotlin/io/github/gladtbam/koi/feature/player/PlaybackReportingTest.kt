package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.StoppedReports
import io.github.gladtbam.koi.core.model.FilmPart
import io.github.gladtbam.koi.core.model.FilmParts
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.QueuedItem
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackReportingTest {

    private class Stopped(
        val report: PlaybackReport,
        val movedAt: Long,
        val parentIds: Set<String>,
        val unfinished: Job?,
    )

    /** 按发生的先后记下来的。 */
    private val log = mutableListOf<String>()
    private val sent = mutableListOf<PlaybackReport>()
    private val stopped = mutableListOf<Stopped>()
    private var answer: suspend () -> ServerResult<Unit> = { ServerResult.Success(Unit) }

    private val server = object : PlaybackService by unused() {
        override suspend fun reportStart(session: Session, report: PlaybackReport) = receive("开始", report)

        override suspend fun reportProgress(session: Session, report: PlaybackReport) = receive("进度", report)

        override suspend fun stopTranscode(session: Session, playSessionId: String): ServerResult<Unit> {
            log += "停转码 $playSessionId"
            return ServerResult.Success(Unit)
        }

        private suspend fun receive(kind: String, report: PlaybackReport): ServerResult<Unit> {
            log += "$kind ${report.positionMillis / 1000}"
            sent += report
            return answer()
        }
    }

    private val stoppedReports = object : StoppedReports by unused() {
        override suspend fun report(
            session: Session,
            report: PlaybackReport,
            movedAtMillis: Long,
            parentIds: Set<String>,
            unfinished: Job?,
        ) {
            log += "结束 ${report.itemId} ${report.positionMillis / 1000}"
            stopped += Stopped(report, movedAtMillis, parentIds, unfinished)
        }
    }

    private val queue = object : ReportedQueue {
        override var queue = PlayQueue.of(PlaybackRequest("e1", queue = listOf("e1", "e2")))
        private var reported: List<QueuedItem>? = null

        override val unreported get() = queue.items.takeIf { it !== reported }

        override fun onReported(items: List<QueuedItem>) {
            reported = items
        }

        override fun forgetReported() {
            reported = null
        }
    }

    private val stage = stage()
    private var position: PlaybackPosition? = at(seconds = 100)
    private var now = 1_000L

    private fun at(seconds: Long, isPlaying: Boolean = true, ended: Boolean = false) =
        PlaybackPosition(seconds * 1000, DURATION, isPlaying, ended)

    private fun TestScope.reporting() = PlaybackReporting(
        stage,
        backgroundScope,
        backgroundScope,
        server,
        stoppedReports,
        rewatched = { _, item, finished -> log += "重看 ${item.id} $finished" },
        queue,
        position = { position },
        nowMillis = { now },
    )

    private fun TestScope.expect(vararg events: String) {
        runCurrent()
        assertEquals(events.toList(), log)
        log.clear()
    }

    @Test
    fun `准备好了才报告开始，只报告一次，开始之前不报告进度`() = runTest {
        val reporting = reporting()
        reporting.progress()
        expect()
        assertTrue(reporting.onReady())
        expect("开始 100")
        assertFalse(reporting.onReady())
        position = at(seconds = 110, isPlaying = false)
        reporting.progress()
        expect("进度 110")
        assertTrue(sent.last().isPaused)
        assertEquals(sent.first().playSessionId, sent.last().playSessionId)
    }

    @Test
    fun `每十秒报告一次，暂停时不报告`() = runTest {
        val reporting = reporting()
        reporting.keepReporting()
        reporting.keepReporting()
        reporting.onReady()
        expect("开始 100")
        position = at(seconds = 110)
        advanceTimeBy(PlaybackReporting.PROGRESS_INTERVAL_MS)
        expect("进度 110")
        position = at(seconds = 115, isPlaying = false)
        advanceTimeBy(PlaybackReporting.PROGRESS_INTERVAL_MS * 3)
        expect()
    }

    @Test
    fun `结束时先记下重看到哪一集，再报告看到了哪里`() = runTest {
        stage.show(PlayerUiState.Ready(item = episode("e1").copy(seasonId = "season")))
        val reporting = reporting()
        reporting.onReady()
        expect("开始 100")
        position = at(seconds = 200)
        now = 5_000
        reporting.finish {}
        expect("重看 e1 false", "结束 e1 200")
        assertEquals(setOf("season", "series"), stopped.single().parentIds)
        assertEquals(5_000, stopped.single().movedAt)
        assertNotNull(stopped.single().unfinished)

        // 下一次播放是新的，没准备好之前不算开始
        reporting.useSession(null)
        reporting.progress()
        reporting.onReady()
        expect("开始 200")
        assertNotEquals(sent.first().playSessionId, sent.last().playSessionId)
    }

    @Test
    fun `先放掉播放器再报告，免得服务器停掉转码后播放器又来取`() = runTest {
        stage.source = streamSource
        val reporting = PlaybackReporting(
            stage, backgroundScope, CoroutineScope(Dispatchers.Unconfined), server, stoppedReports, { _, _, _ -> },
            queue, { position }, { now },
        )
        reporting.finish { log += "放掉" }
        reporting.onReady()
        reporting.finish { log += "放掉" }
        assertEquals(listOf("放掉", "停转码", "开始", "放掉", "结束"), log.map { it.substringBefore(" ") })
    }

    @Test
    fun `暂停过又接着播的，结束时报告现在的时刻`() = runTest {
        val reporting = reporting()
        reporting.onReady()
        now = 3_000
        reporting.onMoved()
        now = 9_000
        reporting.finish {}
        runCurrent()
        assertEquals(9_000, stopped.single().movedAt)
    }

    @Test
    fun `停着的时候结束，报告的是停下的时刻，不带到下一集`() = runTest {
        val reporting = reporting()
        reporting.onReady()
        position = at(seconds = 200, isPlaying = false)
        now = 3_000
        reporting.onMoved()
        now = 9_000
        reporting.finish {}
        reporting.onReady()
        reporting.finish {}
        runCurrent()
        assertEquals(listOf(3_000L, 9_000L), stopped.map { it.movedAt })
    }

    @Test
    fun `播完、跳过片尾时报告片长，跳过片尾只算这一集的`() = runTest {
        val reporting = reporting()
        reporting.onReady()
        position = at(seconds = 1195, isPlaying = false, ended = true)
        reporting.finish {}
        expect("开始 100", "重看 e1 true", "结束 e1 1200")

        position = at(seconds = 900)
        reporting.onReady()
        reporting.onSkippedToEnd()
        reporting.finish {}
        expect("开始 900", "重看 e1 true", "结束 e1 1200")

        // 播放器已经没有了，也要清掉
        reporting.onSkippedToEnd()
        position = null
        reporting.finish {}
        position = at(seconds = 10)
        reporting.onReady()
        reporting.finish {}
        expect("开始 10", "重看 e1 false", "结束 e1 10")
    }

    @Test
    fun `没开始播放就结束时不报告看到了哪里，只让服务器停掉转码`() = runTest {
        val reporting = reporting()
        reporting.finish {}
        expect()
        stage.source = streamSource
        reporting.useSession(streamSource.playSessionId)
        reporting.finish {}
        expect("停转码 transcode")
    }

    @Test
    fun `不记录时什么都不报告，转码照样停掉`() = runTest {
        val reporting = reporting()
        reporting.recorded = false
        assertTrue(reporting.onReady())
        reporting.progress()
        reporting.onSkippedToEnd()
        reporting.finish { log += "放掉" }
        expect("放掉")
        stage.source = streamSource
        reporting.useSession(streamSource.playSessionId)
        reporting.onReady()
        reporting.finish {}
        expect("停转码 transcode")
        // 下一个照常记录
        stage.source = originalSource
        reporting.recorded = true
        reporting.onReady()
        reporting.finish {}
        expect("开始 100", "重看 e1 false", "结束 e1 100")
    }

    @Test
    fun `播放队列报成了才不再带，每次开始都重新带上`() = runTest {
        val reporting = reporting()
        answer = { ServerResult.Failure(ServerError.UNREACHABLE) }
        reporting.onReady()
        runCurrent()
        answer = { ServerResult.Success(Unit) }
        reporting.progress()
        runCurrent()
        reporting.progress()
        runCurrent()
        assertEquals(listOf(true, true, false), sent.map { it.queue != null })
        assertEquals("e1", sent.last().queuedItem?.itemId)

        // 上一集的报告晚到，不算这一集报过了
        val late = CompletableDeferred<Unit>()
        queue.queue = queue.queue.next()!!
        queue.forgetReported()
        answer = {
            late.await()
            ServerResult.Success(Unit)
        }
        reporting.progress()
        runCurrent()
        reporting.finish {}
        answer = { ServerResult.Success(Unit) }
        late.complete(Unit)
        runCurrent()
        reporting.onReady()
        runCurrent()
        assertNotNull(sent.last().queue)
    }

    @Test
    fun `分段影片最后一段看完时，再报告整部片看完`() = runTest {
        val film = movie("cd1").copy(runTimeMillis = DURATION)
        val parts =
            FilmParts(
                itemDetail(film),
                listOf(FilmPart("cd2", DURATION, resumePositionMillis = null, lastPlayed = null)),
            )
        stage.filmParts = parts
        stage.playing = playing(film)
        stage.show(PlayerUiState.Ready(item = film))
        val reporting = reporting()
        reporting.onReady()
        position = at(seconds = 1200, isPlaying = false, ended = true)
        reporting.finish {}
        runCurrent()
        // 后面还有一段，不能让服务器把整部片标成看过
        assertTrue(stopped.single().report.positionMillis < DURATION * 9 / 10)
        assertTrue("重看 cd1 false" in log)

        val second = parts.next("cd1")!!
        stage.playing = playing(second)
        stage.show(PlayerUiState.Ready(item = second))
        reporting.onReady()
        reporting.finish {}
        runCurrent()
        assertEquals(listOf("cd1", "cd2", "cd1"), stopped.map { it.report.itemId })
        assertEquals(setOf("cd1"), stopped[1].parentIds)
        assertTrue("重看 cd2 true" in log)
    }

    @Test
    fun `没有播放器时什么都不报告`() = runTest {
        position = null
        val reporting = reporting()
        reporting.onReady()
        reporting.progress()
        reporting.finish {}
        expect()
        assertNull(stopped.firstOrNull())
    }

    private companion object {
        const val DURATION = 1_200_000L
    }
}
