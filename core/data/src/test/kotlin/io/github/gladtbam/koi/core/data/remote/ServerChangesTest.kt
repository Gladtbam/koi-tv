package io.github.gladtbam.koi.core.data.remote

import io.github.gladtbam.koi.core.data.CollectionIndex
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.RefreshCause
import io.github.gladtbam.koi.core.data.readySession
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.ServerChange
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerMessage
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeDeviceName
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ServerChangesTest {

    private val koi = Session(
        server = ServerInfo(
            id = "s1",
            name = "家里",
            baseUrl = "https://nas",
            version = "10.11",
            type = ServerType.JELLYFIN,
        ),
        userId = "u1",
        userName = "koi",
        accessToken = "t",
    )
    private val other = koi.copy(userId = "u2", accessToken = "t2")

    private val messages = MutableSharedFlow<ServerMessage>(extraBufferCapacity = 64)
    private val service = object : RemoteControlService by unused() {
        override fun messages(session: Session): Flow<ServerMessage> = messages
    }

    /** 记下各接口读了几次。 */
    private class Library : MediaLibraryService by unused() {
        var libraryCalls = 0
        var collectionCalls = 0

        override suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>> {
            libraryCalls++
            return ServerResult.Success(listOf(MediaLibrary("shows", "剧集", LibraryType.TV_SHOWS, image = null)))
        }

        override suspend fun collections(session: Session): ServerResult<List<MediaItem>> {
            collectionCalls++
            return ServerResult.Success(emptyList())
        }
    }

    private val library = Library()
    private val active = MutableStateFlow<Session?>(koi)
    private val events = PlaybackEvents()
    private val libraryChanged =
        ServerChange.LibraryChanged(added = true, changedIds = emptySet(), libraryIds = setOf("shows"))

    /** 每次刷新的时间，从打开 Koi 起算。 */
    private val refreshes = mutableListOf<Long>()

    private inner class Started(
        val ready: ReadySession,
        val remote: RemoteControl,
        val libraries: MediaLibraries,
        val index: CollectionIndex,
    )

    /** Koi 打开着，已经连上服务器。 */
    private fun TestScope.started(): Started {
        val ready = readySession(active)
        val remote = RemoteControl(ready, service, FakeDeviceName())
        val libraries = MediaLibraries(library, backgroundScope) { currentTime }
        val index = CollectionIndex(library, backgroundScope) { currentTime }
        ServerChanges(ready, remote, remote.hasPlayer, events, libraries, index) { currentTime }.start(backgroundScope)
        remote.start(backgroundScope)
        backgroundScope.launch {
            events.refreshes.collect { if (it == RefreshCause.SERVER_CHANGE) refreshes += currentTime }
        }
        ready.setForeground(true)
        runCurrent()
        send(ServerChange.Connected)
        return Started(ready, remote, libraries, index)
    }

    private fun TestScope.send(message: ServerMessage) {
        messages.tryEmit(message)
        runCurrent()
    }

    private fun TestScope.pass(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    @Test
    fun `刚打开、连上服务器时不用刷新`() = runTest {
        started()
        pass(ServerChanges.MAX_WAIT_MS * 10)
        assertEquals(emptyList<Long>(), refreshes)
    }

    @Test
    fun `连着来的几条攒到安静了刷新一次`() = runTest {
        started()
        send(ServerChange.UserDataChanged)
        pass(1_000)
        send(ServerChange.UserDataChanged)
        send(libraryChanged)
        pass(ServerChanges.QUIET_MS - 1)
        assertEquals(emptyList<Long>(), refreshes)

        pass(1)
        assertEquals(listOf(1_000 + ServerChanges.QUIET_MS), refreshes)
    }

    @Test
    fun `扫描媒体库时一直有新的，也隔一段时间才刷新一次`() = runTest {
        started()
        repeat(600) {
            send(libraryChanged)
            pass(1_000)
        }
        pass(ServerChanges.LIBRARY_GAP_MS + ServerChanges.QUIET_MS)

        assertEquals(ServerChanges.MAX_WAIT_MS, refreshes.first())
        val gaps = refreshes.zipWithNext { a, b -> b - a }
        assertEquals(refreshes.toString(), true, gaps.isNotEmpty() && gaps.all { it >= ServerChanges.LIBRARY_GAP_MS })
    }

    @Test
    fun `扫描的时候在手机上看完了一集，不用等扫描的间隔`() = runTest {
        started()
        send(libraryChanged)
        pass(ServerChanges.QUIET_MS)
        send(libraryChanged)
        send(ServerChange.UserDataChanged)
        pass(ServerChanges.USER_DATA_GAP_MS)
        assertEquals(listOf(ServerChanges.QUIET_MS, ServerChanges.QUIET_MS + ServerChanges.USER_DATA_GAP_MS), refreshes)
    }

    @Test
    fun `自己的改动服务器也会发回来，不再刷新一次`() = runTest {
        started()
        // 还没存完就发回来了
        val saved = CompletableDeferred<Unit>()
        val save = backgroundScope.launch {
            events.whileChanging {
                saved.await()
                events.onUserDataChanged("e1")
            }
        }
        runCurrent()
        send(ServerChange.UserDataChanged)
        pass(ServerChanges.MAX_WAIT_MS)
        saved.complete(Unit)
        save.join()
        // 存完以后才发回来
        pass(500)
        send(ServerChange.UserDataChanged)
        pass(ServerChanges.MAX_WAIT_MS)
        assertEquals(emptyList<Long>(), refreshes)

        // 过了一阵子的是别处改的
        send(ServerChange.UserDataChanged)
        pass(ServerChanges.QUIET_MS)
        assertEquals(1, refreshes.size)
    }

    @Test
    fun `播放时不刷新，退出播放后只刷新一次`() = runTest {
        val remote = started().remote
        val player = backgroundScope.launch { remote.playerCommands().collect {} }
        runCurrent()
        send(libraryChanged)
        pass(ServerChanges.LIBRARY_GAP_MS)
        send(ServerChange.UserDataChanged)
        pass(ServerChanges.LIBRARY_GAP_MS)
        assertEquals(emptyList<Long>(), refreshes)

        // 退出播放时报告进度，页面因为它已经刷新一遍
        events.whileChanging {
            player.cancel()
            runCurrent()
            pass(ServerChanges.SETTLE_MS * 2)
            events.onUserDataChanged("e1")
        }
        pass(ServerChanges.LIBRARY_GAP_MS)
        assertEquals(emptyList<Long>(), refreshes)
    }

    @Test
    fun `退出播放时没有报告进度，攒着的自己刷新`() = runTest {
        val remote = started().remote
        val player = backgroundScope.launch { remote.playerCommands().collect {} }
        runCurrent()
        send(libraryChanged)
        pass(ServerChanges.LIBRARY_GAP_MS)
        player.cancel()
        runCurrent()
        assertEquals(emptyList<Long>(), refreshes)
        pass(ServerChanges.LIBRARY_GAP_MS)
        assertEquals(listOf(ServerChanges.LIBRARY_GAP_MS + ServerChanges.SETTLE_MS), refreshes)
    }

    @Test
    fun `离开一阵子再回来，一连上就刷新一次，连不上时晚一点也刷新`() = runTest {
        val ready = started().ready
        ready.setForeground(false)
        pass(ReadySession.AWAY_AFTER_MS + 1)
        ready.setForeground(true)
        runCurrent()
        pass(1_000)
        assertEquals(0, refreshes.size)
        send(ServerChange.Connected)
        assertEquals(1, refreshes.size)
        pass(ServerChanges.MAX_WAIT_MS)
        assertEquals(1, refreshes.size)

        ready.setForeground(false)
        pass(ReadySession.AWAY_AFTER_MS + 1)
        ready.setForeground(true)
        runCurrent()
        pass(ServerChanges.RETURN_WAIT_MS)
        assertEquals(2, refreshes.size)
    }

    @Test
    fun `离开一小会儿不刷新，断线重连后刷新`() = runTest {
        val ready = started().ready
        ready.setForeground(false)
        pass(ReadySession.AWAY_AFTER_MS / 2)
        ready.setForeground(true)
        pass(ServerChanges.MAX_WAIT_MS)
        assertEquals(0, refreshes.size)

        send(ServerChange.Connected)
        pass(ServerChanges.QUIET_MS)
        assertEquals(1, refreshes.size)
    }

    @Test
    fun `连接一会儿就断一次时，隔一段时间才刷新一次`() = runTest {
        started()
        pass(ServerChanges.MAX_WAIT_MS)
        repeat(4) {
            send(ServerChange.Connected)
            pass(ServerChanges.LIBRARY_GAP_MS / 4)
        }
        assertEquals(1, refreshes.size)
        pass(ServerChanges.QUIET_MS)
        assertEquals(2, refreshes.size)
    }

    @Test
    fun `换了账号不刷新，页面是重新打开的`() = runTest {
        started()
        send(ServerChange.UserDataChanged)
        active.value = other
        runCurrent()
        send(ServerChange.Connected)
        pass(ServerChanges.MAX_WAIT_MS)
        assertEquals(0, refreshes.size)
    }

    @Test
    fun `媒体库变了时马上丢掉媒体库列表，合集的索引动到了才丢`() = runTest {
        val app = started()
        app.libraries.get(koi)
        app.index.collectionsContaining(koi, "m1")

        // 剧集库里多了一集：第二条来时媒体库列表已经丢了，也还认得出是剧集库
        send(libraryChanged)
        send(libraryChanged)
        app.libraries.get(koi)
        app.index.collectionsContaining(koi, "m1")
        assertEquals(2, library.libraryCalls)
        assertEquals(1, library.collectionCalls)

        send(ServerChange.UserDataChanged)
        app.libraries.get(koi)
        assertEquals(2, library.libraryCalls)

        send(libraryChanged.copy(libraryIds = setOf("new")))
        app.index.collectionsContaining(koi, "m1")
        assertEquals(2, library.collectionCalls)
    }
}
