package io.github.gladtbam.koi.core.data.sync

import androidx.datastore.core.DataStore
import io.github.gladtbam.koi.core.data.DataStoreFontRulesRepository
import io.github.gladtbam.koi.core.data.FakePosterSize
import io.github.gladtbam.koi.core.data.FakeTheme
import io.github.gladtbam.koi.core.data.FakeTitleDisplay
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.StoredFontRules
import io.github.gladtbam.koi.core.data.readySession
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
import io.github.gladtbam.koi.core.model.ClientSettings
import io.github.gladtbam.koi.core.model.ClientSettingsService
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleDisplay
import io.github.gladtbam.koi.core.testing.FakeHomeLayoutRepository
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsSyncTest {

    private class MemoryStore<T>(initial: T) : DataStore<T> {
        override val data = MutableStateFlow(initial)

        override suspend fun updateData(transform: suspend (t: T) -> T): T =
            transform(data.value).also { data.value = it }
    }

    /** 每个账号在服务器上各有一份。 */
    private class Server : ClientSettingsService {
        val stored = mutableMapOf<String, Map<String, String>>()
        val requests = mutableListOf<String>()
        val writes get() = requests.count { it.startsWith("write") }
        var error: ServerError? = null
        var writeError: ServerError? = null

        /** 说存下了，其实没有。 */
        var forgetful = false
        var hangs = false

        /** 每次读之前先做的事。 */
        var beforeRead: suspend () -> Unit = {}

        override suspend fun read(session: Session): ServerResult<ClientSettings> {
            requests += "read ${session.accessToken}"
            if (hangs) awaitCancellation()
            beforeRead()
            error?.let { return ServerResult.Failure(it) }
            return ServerResult.Success(ClientSettings(stored[session.key].orEmpty(), "原文"))
        }

        override suspend fun save(
            session: Session,
            read: ClientSettings,
            changes: Map<String, String?>,
        ): ServerResult<Unit> {
            requests += "write ${session.accessToken}"
            (error ?: writeError)?.let { return ServerResult.Failure(it) }
            assertEquals("原文", read.raw)
            val updated = read.values.toMutableMap()
            for ((key, value) in changes) if (value == null) updated -= key else updated[key] = value
            if (!forgetful) stored[session.key] = updated
            return ServerResult.Success(Unit)
        }
    }

    private val server = Server()

    private fun session(user: String, token: String = "token-$user") = Session(
        ServerInfo("server-1", "家里的服务器", "12.0.0", ServerType.JELLYFIN, "http://192.168.1.10:8096"),
        userId = "id-$user",
        userName = user,
        accessToken = token,
    )

    private val xiaoming = session("ming")
    private val xiaohong = session("hong")

    /** 一台电视。设置和进度在 [restart] 后还在。 */
    private inner class Tv(private val test: TestScope, active: Session = xiaoming) {
        val active = MutableStateFlow<Session?>(active)
        val playback = FakePlaybackSettingsRepository()
        val layouts = FakeHomeLayoutRepository()
        val fonts = DataStoreFontRulesRepository(MemoryStore(StoredFontRules()))
        val theme = FakeTheme()
        val posters = FakePosterSize()
        val titles = FakeTitleDisplay()
        val progress = MemoryStore(StoredSync())
        val playing = MutableStateFlow(false)
        val logged = mutableListOf<String>()
        private var running: Job? = null
        private var ids = 0
        lateinit var ready: ReadySession
        lateinit var sync: DefaultSettingsSync

        suspend fun open(): Tv = apply {
            ready = test.readySession(active)
            sync = DefaultSettingsSync(
                progress,
                SyncedSettingsStore(playback, layouts, fonts, theme, posters, titles),
                server,
                ready,
                playing,
                background = EmptyCoroutineContext,
                newId = { "tv-${hashCode()}-${ids++}" },
                log = { logged += it },
            )
            val job = Job(test.backgroundScope.coroutineContext[Job])
            running = job
            sync.start(CoroutineScope(test.backgroundScope.coroutineContext + job))
            active.value?.let { sync.activate(it.key) }
            ready.setForeground(true)
            test.runCurrent()
        }

        /** 关掉 Koi，过一会儿再打开。 */
        suspend fun restart() {
            running?.cancel()
            open()
        }

        suspend fun switchTo(session: Session) {
            active.value = session
            sync.activate(session.key)
            test.runCurrent()
        }

        /** 离开很久再回来。 */
        fun comeBack() {
            ready.setForeground(false)
            test.advanceTimeBy(ReadySession.AWAY_AFTER_MS + 1)
            ready.setForeground(true)
            test.runCurrent()
        }

        suspend fun change(transform: (PlaybackSettings) -> PlaybackSettings) {
            playback.update(transform)
            test.runCurrent()
        }

        val settings get() = playback.current

        suspend fun status(session: Session = xiaoming) = sync.status(session.key).first()
    }

    private suspend fun TestScope.tv(active: Session = xiaoming) = Tv(this, active).open()

    private fun TestScope.uploaded() = advanceTimeBy(DefaultSettingsSync.DEBOUNCE_MS + 1)

    private fun TestScope.confirmed() = advanceTimeBy(DefaultSettingsSync.CONFIRM_MS + 1)

    private val short: (PlaybackSettings) -> PlaybackSettings = { it.copy(resumeRewindSeconds = 5) }

    @Test
    fun `默认关着，什么都不请求`() = runTest {
        val tv = tv()
        tv.change(short)
        advanceTimeBy(DefaultSettingsSync.RETRY_MAX_MS)
        assertEquals(SyncStatus.OFF, tv.status())
        assertEquals(emptyList<String>(), server.requests)
    }

    @Test
    fun `服务器上还没有时写上这台电视的，确认以后不再请求`() = runTest {
        val tv = tv()
        tv.change(short)
        assertEquals(TurnOnResult.Done, tv.sync.turnOn(xiaoming))
        assertEquals(SyncStatus.ON, tv.status())
        assertTrue(
            server.stored.getValue(xiaoming.key).keys.containsAll(SyncedSettingsCodec.SECTIONS.map { "koi.$it" }),
        )
        confirmed()
        val requests = server.requests.size
        advanceTimeBy(DefaultSettingsSync.RETRY_MAX_MS)
        assertEquals(requests, server.requests.size)
        assertEquals(1, server.writes)
    }

    @Test
    fun `服务器上有不一样的时先问，选之前什么都不变`() = runTest {
        tv().apply { change(short) }.sync.turnOn(xiaoming)
        val before = server.stored.getValue(xiaoming.key)

        val other = tv()
        other.theme.value = "matcha"
        assertEquals(TurnOnResult.Choose, other.sync.turnOn(xiaoming))
        assertEquals(SyncStatus.OFF, other.status())
        assertEquals(0, other.settings.resumeRewindSeconds)
        assertEquals(before, server.stored[xiaoming.key])

        assertEquals(TurnOnResult.Done, other.sync.turnOn(xiaoming, SettingsSide.SERVER))
        assertEquals(5, other.settings.resumeRewindSeconds)
        assertEquals("blue", other.theme.value)
        uploaded()
        confirmed()
        assertEquals(before, server.stored[xiaoming.key])
    }

    @Test
    fun `留这台电视的，别的电视跟着换`() = runTest {
        val first = tv().apply { change(short) }
        first.sync.turnOn(xiaoming)
        confirmed()

        val other = tv()
        other.theme.value = "matcha"
        other.posters.set(PosterSize.LARGE)
        other.titles.set(TitleDisplay.ORIGINAL)
        other.layouts.update(xiaoming.key) { it.copy(mergeNextUp = true) }
        other.fonts.setStyle(SubtitleFontStyle.KAI, "霞鹜文楷")
        assertEquals(TurnOnResult.Done, other.sync.turnOn(xiaoming, SettingsSide.THIS_TV))
        first.comeBack()
        assertEquals(0, first.settings.resumeRewindSeconds)
        assertEquals("matcha", first.theme.value)
        assertEquals(PosterSize.LARGE, first.posters.size.value)
        assertEquals(TitleDisplay.ORIGINAL, first.titles.display.value)
        assertTrue(first.layouts.layout(xiaoming.key).first().mergeNextUp)
        assertEquals("霞鹜文楷", first.fonts.rules.first().styles[SubtitleFontStyle.KAI])
    }

    @Test
    fun `两边一样时不用问`() = runTest {
        tv().sync.turnOn(xiaoming)
        assertEquals(TurnOnResult.Done, tv().sync.turnOn(xiaoming))
    }

    @Test
    fun `没连上、没存下时开不了，设置不变`() = runTest {
        val tv = tv()
        server.error = ServerError.UNREACHABLE
        assertEquals(TurnOnResult.Failed(ServerError.UNREACHABLE), tv.sync.turnOn(xiaoming))
        server.error = null
        server.writeError = ServerError.NOT_ALLOWED
        assertEquals(TurnOnResult.Failed(ServerError.NOT_ALLOWED), tv.sync.turnOn(xiaoming))
        server.writeError = null
        server.forgetful = true
        assertEquals(TurnOnResult.Failed(ServerError.UNKNOWN), tv.sync.turnOn(xiaoming))
        assertEquals(SyncStatus.OFF, tv.status())
        assertEquals(StoredSync(), tv.progress.data.value)
    }

    @Test
    fun `连着改几项，停下来后写一次，不会来回写`() = runTest {
        val tv = tv().apply { sync.turnOn(xiaoming) }
        val other = tv().apply { sync.turnOn(xiaoming) }
        confirmed()
        val writes = server.writes
        repeat(5) { n ->
            tv.change { it.copy(resumeRewindSeconds = n + 1) }
            advanceTimeBy(1_000)
        }
        assertEquals(writes, server.writes)
        uploaded()
        assertEquals(writes + 1, server.writes)
        confirmed()

        other.comeBack()
        assertEquals(5, other.settings.resumeRewindSeconds)
        repeat(3) {
            uploaded()
            confirmed()
            tv.comeBack()
            other.comeBack()
        }
        assertEquals(writes + 1, server.writes)
    }

    @Test
    fun `连不上时过一会儿再试，关掉 Koi 也不丢`() = runTest {
        val tv = tv().apply { sync.turnOn(xiaoming) }
        confirmed()
        server.error = ServerError.UNREACHABLE
        tv.change(short)
        uploaded()
        assertEquals(SyncStatus.FAILING, tv.status())
        assertEquals(listOf("Settings not synced: UNREACHABLE"), tv.logged)
        val requests = server.requests.size
        advanceTimeBy(DefaultSettingsSync.RETRY_MIN_MS + 1)
        assertEquals(requests + 1, server.requests.size)

        tv.restart()
        server.error = null
        advanceTimeBy(DefaultSettingsSync.RETRY_MIN_MS + 1)
        assertEquals(SyncStatus.ON, tv.status())
        val other = tv()
        other.sync.turnOn(xiaoming, SettingsSide.SERVER)
        assertEquals(5, other.settings.resumeRewindSeconds)
    }

    @Test
    fun `写的时候断了，下次打开时补上`() = runTest {
        val tv = tv().apply { sync.turnOn(xiaoming) }
        confirmed()
        server.writeError = ServerError.UNREACHABLE
        tv.change(short)
        uploaded()
        server.writeError = null
        tv.restart()
        confirmed()
        assertTrue("\"resumeRewindSeconds\":5" in server.stored.getValue(xiaoming.key).getValue("koi.playback"))
        assertEquals(5, tv.settings.resumeRewindSeconds)
    }

    @Test
    fun `登录失效时不再试，重新登录后接着同步`() = runTest {
        val tv = tv().apply { sync.turnOn(xiaoming) }
        confirmed()
        server.error = ServerError.SESSION_EXPIRED
        tv.change(short)
        uploaded()
        val requests = server.requests.size
        advanceTimeBy(DefaultSettingsSync.RETRY_MAX_MS * 3)
        assertEquals(requests, server.requests.size)

        server.error = null
        tv.active.value = null
        runCurrent()
        tv.switchTo(xiaoming.copy(accessToken = "token-new"))
        uploaded()
        assertEquals("write token-new", server.requests.last())
        assertEquals(SyncStatus.ON, tv.status())
    }

    @Test
    fun `播放时不换电视上的，改的照样写上去，关了播放页再换`() = runTest {
        val tv = tv().apply { sync.turnOn(xiaoming) }
        val other = tv().apply { sync.turnOn(xiaoming) }
        other.change { it.copy(pauseInfo = false) }
        uploaded()
        confirmed()

        tv.playing.value = true
        val requests = server.requests.size
        tv.comeBack()
        assertEquals(requests, server.requests.size)
        tv.change { it.copy(subtitleLook = it.subtitleLook.brightened(hdr = true, -3)) }
        uploaded()
        confirmed()
        assertTrue(tv.settings.pauseInfo)
        other.comeBack()
        assertEquals(70, other.settings.subtitleLook.hdrBrightnessPercent)
        assertEquals(100, other.settings.subtitleLook.brightnessPercent)
        assertFalse(other.settings.pauseInfo)

        tv.playing.value = false
        runCurrent()
        assertEquals(other.settings, tv.settings)
    }

    @Test
    fun `关掉后留着正在用的设置，不再请求`() = runTest {
        val tv = tv().apply { change(short) }
        tv.sync.turnOn(xiaoming)
        confirmed()
        tv.sync.turnOff(xiaoming.key)
        runCurrent()
        val requests = server.requests.size
        tv.change { it.copy(pauseInfo = false) }
        tv.comeBack()
        uploaded()
        assertEquals(requests, server.requests.size)
        assertEquals(5, tv.settings.resumeRewindSeconds)
        assertEquals(StoredSync(), tv.progress.data.value)
        assertTrue(server.stored.getValue(xiaoming.key).isNotEmpty())
    }

    @Test
    fun `没开同步的账号用电视自己的那一套，改了也不会写到别人的服务器上`() = runTest {
        val tv = tv().apply { change(short) }
        val other = tv().apply {
            change { it.copy(resumeRewindSeconds = 30) }
            theme.value = "matcha"
        }
        other.sync.turnOn(xiaoming)
        tv.sync.turnOn(xiaoming, SettingsSide.SERVER)
        confirmed()
        assertEquals(30, tv.settings.resumeRewindSeconds)
        val stored = server.stored.getValue(xiaoming.key)

        tv.switchTo(xiaohong)
        assertEquals(5, tv.settings.resumeRewindSeconds)
        assertEquals("blue", tv.theme.value)
        // 小红改电视自己的那一套，跟着设备的设置也改了
        tv.change { it.copy(resumeRewindSeconds = 10, nightMode = true) }
        uploaded()
        assertEquals(stored, server.stored[xiaoming.key])
        assertNull(server.stored[xiaohong.key])

        tv.switchTo(xiaoming)
        uploaded()
        confirmed()
        assertEquals(30, tv.settings.resumeRewindSeconds)
        assertEquals("matcha", tv.theme.value)
        assertTrue(tv.settings.nightMode)
        assertEquals(stored.getValue("koi.playback"), server.stored.getValue(xiaoming.key)["koi.playback"])

        tv.switchTo(xiaohong)
        assertEquals(10, tv.settings.resumeRewindSeconds)
        assertEquals("blue", tv.theme.value)
    }

    @Test
    fun `两个账号都开着时各用各的，没写上去的改动等回来再写`() = runTest {
        val tv = tv().apply { sync.turnOn(xiaoming) }
        confirmed()
        tv.switchTo(xiaohong)
        tv.change { it.copy(pauseInfo = false) }
        assertEquals(TurnOnResult.Done, tv.sync.turnOn(xiaohong))
        confirmed()

        tv.switchTo(xiaoming)
        assertTrue(tv.settings.pauseInfo)
        tv.change(short)
        // 还没来得及写就换了账号
        tv.switchTo(xiaohong)
        uploaded()
        confirmed()
        assertEquals(0, tv.settings.resumeRewindSeconds)
        assertFalse(server.stored.getValue(xiaohong.key).getValue("koi.playback").contains("\"resumeRewindSeconds\":5"))
        assertFalse(server.stored.getValue(xiaoming.key).getValue("koi.playback").contains("\"resumeRewindSeconds\":5"))

        tv.switchTo(xiaoming)
        assertEquals(5, tv.settings.resumeRewindSeconds)
        uploaded()
        assertTrue(server.stored.getValue(xiaoming.key).getValue("koi.playback").contains("\"resumeRewindSeconds\":5"))
    }

    @Test
    fun `开的时候换了账号就不开了，不动新账号的设置`() = runTest {
        tv().apply { change(short) }.sync.turnOn(xiaoming)
        val tv = tv()
        server.beforeRead = {
            server.beforeRead = {}
            tv.switchTo(xiaohong)
        }
        assertEquals(TurnOnResult.Failed(ServerError.UNKNOWN), tv.sync.turnOn(xiaoming, SettingsSide.SERVER))
        assertEquals(0, tv.settings.resumeRewindSeconds)
        assertEquals(StoredSync(), tv.progress.data.value)
    }

    @Test
    fun `换账号不等慢的服务器`() = runTest {
        val tv = tv().apply { sync.turnOn(xiaoming) }
        server.hangs = true
        tv.comeBack()
        tv.switchTo(xiaohong)
        assertNull(tv.progress.data.value.loaded)
        assertFalse(tv.progress.data.value.switching)
    }

    @Test
    fun `换账号换到一半时 Koi 被关掉，下次接着换，不把换了一半的存起来`() = runTest {
        val tv = tv().apply { change(short) }
        tv.sync.turnOn(xiaoming)
        confirmed()
        tv.switchTo(xiaohong)
        tv.change { it.copy(resumeRewindSeconds = 30, pauseInfo = false) }

        // 记下了要换成小明的，只换了一部分
        tv.switchTo(xiaoming)
        val halfway = tv.progress.data.value.copy(switching = true)
        tv.change { it.copy(resumeRewindSeconds = 30, pauseInfo = true) }
        tv.progress.data.value = halfway
        tv.restart()
        assertEquals(5, tv.settings.resumeRewindSeconds)
        tv.switchTo(xiaohong)
        assertEquals(30, tv.settings.resumeRewindSeconds)
        assertFalse(tv.settings.pauseInfo)
    }

    @Test
    fun `清除服务器上的，只去掉 Koi 自己的键，别的电视也跟着关掉`() = runTest {
        server.stored[xiaoming.key] = mapOf("chromecastVersion" to "stable")
        val tv = tv().apply { change(short) }
        tv.sync.turnOn(xiaoming)
        val other = tv().apply { sync.turnOn(xiaoming, SettingsSide.SERVER) }
        confirmed()

        assertNull(tv.sync.clearServer(xiaoming))
        assertEquals(mapOf("chromecastVersion" to "stable"), server.stored[xiaoming.key])
        assertEquals(SyncStatus.OFF, tv.status())
        assertEquals(5, tv.settings.resumeRewindSeconds)

        other.change { it.copy(pauseInfo = false) }
        uploaded()
        assertEquals(SyncStatus.OFF, other.status())
        assertEquals(5, other.settings.resumeRewindSeconds)
        assertEquals(mapOf("chromecastVersion" to "stable"), server.stored[xiaoming.key])
    }

    @Test
    fun `没清除成时同步照旧开着`() = runTest {
        val tv = tv().apply { sync.turnOn(xiaoming) }
        confirmed()
        server.error = ServerError.UNREACHABLE
        assertEquals(ServerError.UNREACHABLE, tv.sync.clearServer(xiaoming))
        server.error = null
        server.forgetful = true
        assertEquals(ServerError.UNKNOWN, tv.sync.clearServer(xiaoming))
        assertEquals(SyncStatus.ON, tv.status())
    }

    @Test
    fun `退出账号后忘掉进度，服务器上的留着，别的账号换回电视自己的`() = runTest {
        val tv = tv().apply { change(short) }
        tv.sync.turnOn(xiaoming)
        tv.change { it.copy(resumeRewindSeconds = 30) }
        uploaded()
        confirmed()
        val stored = server.stored.getValue(xiaoming.key)

        tv.sync.forget(xiaoming.key, isLast = false)
        tv.switchTo(xiaohong)
        assertEquals(5, tv.settings.resumeRewindSeconds)
        assertEquals(emptyMap<String, SyncedAccount>(), tv.progress.data.value.accounts)
        assertEquals(stored, server.stored[xiaoming.key])

        // 重新登录后默认关着
        tv.switchTo(xiaoming)
        uploaded()
        assertEquals(SyncStatus.OFF, tv.status())
        assertEquals(stored, server.stored[xiaoming.key])
    }

    @Test
    fun `退出唯一的账号时，正在用的就是电视自己的`() = runTest {
        val tv = tv().apply { change(short) }
        tv.sync.turnOn(xiaoming)
        tv.change { it.copy(resumeRewindSeconds = 30) }
        tv.sync.forget(xiaoming.key, isLast = true)
        assertEquals(StoredSync(), tv.progress.data.value)
        tv.switchTo(xiaohong)
        assertEquals(30, tv.settings.resumeRewindSeconds)
    }
}
