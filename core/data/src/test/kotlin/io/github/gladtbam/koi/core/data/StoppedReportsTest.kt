package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.unused
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StoppedReportsTest {

    private val server = ServerInfo("server-1", "家里的服务器", "12.0.0", ServerType.JELLYFIN, "http://192.168.1.10:8096")
    private val xiaoming = Session(server, userId = "user-1", userName = "小明", accessToken = "token-1")
    private val xiaohong = Session(server, userId = "user-2", userName = "小红", accessToken = "token-2")

    private val store = MemoryStore()
    private val service = Service()
    private val events = PlaybackEvents()
    private val sessions = MutableStateFlow(listOf(xiaoming, xiaohong))
    private val confirmed = MutableStateFlow(true)
    private var serverAnswers = true

    @Test
    fun `报告成功后不留在电视上`() = runTest {
        reports().report(xiaoming, stopped("ep1", 60_000), STOPPED_AT)
        assertEquals(listOf("token-1 ep1 60000"), service.sent)
        assertTrue(store.stops.isEmpty())
    }

    @Test
    fun `没报成的留在电视上，连上后自动补报`() = runTest {
        val changed = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            events.userDataChanged.collect { changed += it }
        }
        val reports = started()
        service.stop = { ServerResult.Failure(ServerError.UNREACHABLE) }
        reports.report(xiaoming, stopped("ep1", 60_000), STOPPED_AT)
        runCurrent()
        assertEquals(listOf("ep1"), store.stops.map { it.itemId })

        service.sent.clear()
        changed.clear()
        service.stop = { ServerResult.Success(Unit) }
        advanceTimeBy(DefaultStoppedReports.FIRST_RETRY_MS + 1)
        assertEquals(listOf("token-1 ep1 60000"), service.sent)
        assertTrue(store.stops.isEmpty())
        // 首页和详情页要跟着刷新
        assertEquals(listOf("ep1"), changed)

        advanceTimeBy(DefaultStoppedReports.MAX_RETRY_MS * 2)
        assertEquals(1, service.sent.size)
    }

    @Test
    fun `上次关掉 Koi 前没报成的，下次打开时补报，每个账号用自己的令牌`() = runTest {
        store.updateData { StoredStops(listOf(stored(xiaoming, "ep1", 60_000), stored(xiaohong, "ep9", 90_000))) }
        started()
        runCurrent()
        assertEquals(listOf("token-1 ep1 60000", "token-2 ep9 90000"), service.sent)
        assertTrue(store.stops.isEmpty())
    }

    @Test
    fun `服务器上有更新的进度时不覆盖`() = runTest {
        store.updateData { StoredStops(listOf(stored(xiaoming, "ep1", 60_000), stored(xiaoming, "ep2", 90_000))) }
        // ep1 之后在手机上接着看了；ep2 最后一次播放就是电视上这次
        service.played = {
            ServerResult.Success(Instant.ofEpochMilli(if (it == "ep1") STOPPED_AT + 1 else STOPPED_AT - 1_000))
        }
        started()
        runCurrent()
        assertEquals(listOf("token-1 ep2 90000"), service.sent)
        assertTrue(store.stops.isEmpty())
    }

    @Test
    fun `地址上不是原来的服务器时不把令牌发过去`() = runTest {
        store.updateData { StoredStops(listOf(stored(xiaoming, "ep1", 60_000))) }
        confirmed.value = false
        started()
        advanceTimeBy(DefaultStoppedReports.FIRST_RETRY_MS + 1)
        assertTrue(service.asked.isEmpty())
        assertEquals(1, store.stops.size)
    }

    @Test
    fun `断网停住很久才退出时，按停住的时刻比较`() = runTest {
        val reports = started()
        service.stop = { ServerResult.Failure(ServerError.UNREACHABLE) }
        // 一小时前断网停在这里，中间在手机上看到了后面
        reports.report(xiaoming, stopped("ep1", 60_000), STOPPED_AT - 3_600_000)
        service.played = { ServerResult.Success(Instant.ofEpochMilli(STOPPED_AT - 1_800_000)) }
        service.sent.clear()
        advanceTimeBy(DefaultStoppedReports.FIRST_RETRY_MS + 1)
        assertTrue(service.sent.isEmpty())
        assertTrue(store.stops.isEmpty())
    }

    @Test
    fun `条目已经删了的不再补报`() = runTest {
        store.updateData { StoredStops(listOf(stored(xiaoming, "gone", 60_000))) }
        service.played = { ServerResult.Failure(ServerError.ITEM_NOT_FOUND) }
        started()
        runCurrent()
        assertTrue(service.sent.isEmpty())
        assertTrue(store.stops.isEmpty())
    }

    @Test
    fun `服务器正在重启、前面的代理回“没有”时先留着，等它起来再补报`() = runTest {
        serverAnswers = false
        service.stop = { ServerResult.Failure(ServerError.ITEM_NOT_FOUND) }
        val reports = started()
        reports.report(xiaoming, stopped("ep1", 60_000), STOPPED_AT)
        service.played = { ServerResult.Failure(ServerError.NOT_ALLOWED) }
        runCurrent()
        assertEquals(listOf("ep1"), store.stops.map { it.itemId })

        serverAnswers = true
        service.sent.clear()
        service.stop = { ServerResult.Success(Unit) }
        service.played = { ServerResult.Success(null) }
        advanceTimeBy(DefaultStoppedReports.FIRST_RETRY_MS + 1)
        assertEquals(listOf("token-1 ep1 60000"), service.sent)
        assertTrue(store.stops.isEmpty())
    }

    @Test
    fun `电视的时钟没对过时存下的，对好时间后照样补报`() = runTest {
        // 盒子断电后从 1970 年开始走
        store.updateData { StoredStops(listOf(stored(xiaoming, "ep1", 60_000).copy(movedAtMillis = 3_600_000))) }
        service.played = { ServerResult.Success(Instant.ofEpochMilli(STOPPED_AT - 1_000)) }
        started()
        runCurrent()
        assertEquals(listOf("token-1 ep1 60000"), service.sent)
        assertTrue(store.stops.isEmpty())
    }

    @Test
    fun `登录失效的账号先留着，重新登录后补报，太久的不要`() = runTest {
        sessions.value = listOf(xiaoming)
        val old = stored(xiaohong, "ep8", 30_000).copy(movedAtMillis = STOPPED_AT - DefaultStoppedReports.KEEP_MS - 1)
        store.updateData { StoredStops(listOf(old, stored(xiaohong, "ep9", 90_000))) }
        started()
        advanceTimeBy(DefaultStoppedReports.MAX_RETRY_MS)
        assertTrue(service.sent.isEmpty())
        assertEquals(listOf("ep9"), store.stops.map { it.itemId })

        sessions.value = listOf(xiaoming, xiaohong.copy(accessToken = "token-3"))
        runCurrent()
        assertEquals(listOf("token-3 ep9 90000"), service.sent)
        assertTrue(store.stops.isEmpty())
    }

    @Test
    fun `服务器不认的令牌不再拿去试，没报成时不让页面刷新`() = runTest {
        val changed = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            events.userDataChanged.collect { changed += it }
        }
        store.updateData {
            StoredStops(
                listOf(
                    stored(xiaohong, "ep1", 60_000),
                    stored(xiaohong, "ep2", 60_000),
                    stored(xiaoming, "ep9", 90_000),
                ),
            )
        }
        service.played = {
            ServerResult.Failure(if (it == "ep9") ServerError.UNREACHABLE else ServerError.SESSION_EXPIRED)
        }
        started()
        advanceTimeBy(DefaultStoppedReports.FIRST_RETRY_MS + 1)
        assertEquals(listOf("ep1", "ep9", "ep9"), service.asked)
        assertTrue(changed.isEmpty())
        assertEquals(3, store.stops.size)
    }

    @Test
    fun `在 Koi 里标记过的不再补报，标记整季和整部剧也算`() = runTest {
        service.stop = { ServerResult.Failure(ServerError.UNREACHABLE) }
        val reports = reports()
        for (id in listOf("ep1", "ep2", "ep3")) {
            reports.report(
                xiaoming,
                stopped(id, 60_000),
                STOPPED_AT,
                setOf("season-$id", "series-1"),
            )
        }
        reports.report(xiaohong, stopped("ep1", 60_000), STOPPED_AT, setOf("series-1"))
        reports.forget(xiaoming, "ep1")
        reports.forget(xiaoming, "season-ep2")
        assertEquals(listOf("ep3", "ep1"), store.stops.map { it.itemId })
        reports.forget(xiaoming, "series-1")
        assertEquals(listOf(xiaohong.key), store.stops.map { it.accountKey })
    }

    @Test
    fun `正在报告的不重复报`() = runTest {
        val reports = started()
        val answer = CompletableDeferred<ServerResult<Unit>>()
        service.stop = { answer.await() }
        backgroundScope.launch { reports.report(xiaoming, stopped("ep1", 60_000), STOPPED_AT) }
        advanceTimeBy(DefaultStoppedReports.MAX_RETRY_MS)
        assertEquals(1, service.sent.size)
        assertEquals(1, store.stops.size)
        answer.complete(ServerResult.Success(Unit))
        runCurrent()
        assertTrue(store.stops.isEmpty())
    }

    @Test
    fun `先等没发完的进度有结果，等太久就不等了`() = runTest {
        val reports = reports()
        val progress = CompletableDeferred<Unit>()
        val stopping =
            backgroundScope.launch {
                reports.report(xiaoming, stopped("ep1", 60_000), STOPPED_AT, unfinished = progress)
            }
        runCurrent()
        // 等着的时候已经存好，这时关掉 Koi 也不会丢
        assertEquals(1, store.stops.size)
        assertTrue(service.sent.isEmpty())
        progress.complete(Unit)
        runCurrent()
        assertTrue(stopping.isCompleted)
        assertEquals(1, service.sent.size)

        val stuck = CompletableDeferred<Unit>()
        backgroundScope.launch { reports.report(xiaoming, stopped("ep2", 60_000), STOPPED_AT, unfinished = stuck) }
        advanceTimeBy(DefaultStoppedReports.UNFINISHED_WAIT_MS + 1)
        assertTrue(stuck.isCancelled)
        assertEquals(2, service.sent.size)
    }

    @Test
    fun `同一部片只留最近一次的，退出账号时删掉`() = runTest {
        service.stop = { ServerResult.Failure(ServerError.UNREACHABLE) }
        val reports = reports()
        reports.report(xiaoming, stopped("ep1", 60_000), STOPPED_AT)
        reports.report(xiaohong, stopped("ep1", 70_000), STOPPED_AT)
        reports.report(xiaoming, stopped("ep1", 80_000), STOPPED_AT)
        assertEquals(listOf(70_000L, 80_000L), store.stops.map { it.positionMillis })
        reports.clear(xiaoming.key)
        assertEquals(listOf(70_000L), store.stops.map { it.positionMillis })
    }

    @Test
    fun `存不下时照常报告`() = runTest {
        store.full = true
        reports().report(xiaoming, stopped("ep1", 60_000), STOPPED_AT)
        assertEquals(1, service.sent.size)
    }

    private fun TestScope.reports(ready: ReadySession = readySession(flowOf(xiaoming))): DefaultStoppedReports {
        val repository = object : SessionRepository by unused() {
            override val sessions: Flow<List<Session>> = this@StoppedReportsTest.sessions
        }
        val addresses = object : ServerAddresses by unused() {
            override suspend fun prepare(key: String, recheck: Boolean) = Unit
            override suspend fun confirm(server: ServerInfo) = confirmed.value
            override suspend fun answers(server: ServerInfo) = serverAnswers
        }
        return DefaultStoppedReports(store, repository, ready, addresses, service, events, { STOPPED_AT }, {})
    }

    private fun TestScope.started(): DefaultStoppedReports {
        val ready = readySession(flowOf(xiaoming))
        ready.setForeground(true)
        return reports(ready).also { it.start(backgroundScope as CoroutineScope) }
    }

    private fun stopped(itemId: String, positionMillis: Long) = PlaybackReport(
        itemId = itemId,
        mediaSourceId = "source-$itemId",
        playSessionId = "play-1",
        positionMillis = positionMillis,
        isPaused = true,
        audioStreamIndex = 1,
        subtitleStreamIndex = null,
    )

    private fun stored(session: Session, itemId: String, positionMillis: Long) =
        StoredStop(session.key, itemId, "source-$itemId", "play-1", positionMillis, STOPPED_AT)

    private class Service : PlaybackService by unused() {
        val sent = mutableListOf<String>()
        val asked = mutableListOf<String>()
        var stop: suspend () -> ServerResult<Unit> = { ServerResult.Success(Unit) }
        var played: (String) -> ServerResult<Instant?> = { ServerResult.Success(null) }

        override suspend fun reportStopped(session: Session, report: PlaybackReport): ServerResult<Unit> {
            sent += "${session.accessToken} ${report.itemId} ${report.positionMillis}"
            return stop()
        }

        override suspend fun lastPlayed(session: Session, itemId: String): ServerResult<Instant?> {
            asked += itemId
            return played(itemId)
        }
    }

    /** 不碰磁盘，时间全由测试的虚拟时钟控制。 */
    private class MemoryStore : DataStore<StoredStops> {
        override val data = MutableStateFlow(StoredStops())
        var full = false
        val stops get() = data.value.stops

        override suspend fun updateData(transform: suspend (t: StoredStops) -> StoredStops): StoredStops {
            if (full) throw IOException("没有空间")
            return transform(data.value).also { data.value = it }
        }
    }

    private companion object {
        const val STOPPED_AT = 1_800_000_000_000L
    }
}
