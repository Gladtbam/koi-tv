package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.sync.SettingsSync
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SignOutTest {

    private val server = ServerInfo("server-1", "家里的服务器", "12.0.0", ServerType.JELLYFIN, "http://192.168.1.10:8096")
    private val xiaoming = Session(server, userId = "user-1", userName = "小明", accessToken = "token-1")
    private val xiaohong = Session(server, userId = "user-2", userName = "小红", accessToken = "token-2")
    private val xiaogang = Session(server, userId = "user-3", userName = "小刚", accessToken = "token-3")

    private val calls = mutableListOf<String>()
    private var logoutAnswer = CompletableDeferred(Unit)
    private val saved = MutableStateFlow(listOf(xiaoming, xiaohong, xiaogang))

    private val signOut = DefaultSignOut(
        sessions = object : SessionRepository by unused() {
            override val sessions: Flow<List<Session>> = saved
        },
        gate = object : AccountGate by unused() {
            override suspend fun leave(key: String, next: String?) {
                calls += "leave $key next $next"
            }
        },
        authenticator = object : ServerAuthenticator by unused() {
            override suspend fun logout(session: Session) {
                calls += "logout ${session.accessToken}"
                logoutAnswer.await()
            }
        },
        searchHistory = object : SearchHistoryRepository by unused() {
            override suspend fun clear(accountKey: String) {
                calls += "clear searches $accountKey"
            }
        },
        stoppedReports = object : StoppedReports by unused() {
            override suspend fun clear(accountKey: String) {
                calls += "clear stops $accountKey"
            }
        },
        fontRules = object : FontRulesRepository by unused() {
            override suspend fun clearMissing(account: String) {
                calls += "clear fonts $account"
            }
        },
        rewatches = object : AccountLists<Rewatch> by unused() {
            override suspend fun clear(accountKey: String) {
                calls += "clear rewatches $accountKey"
            }
        },
        droppedSeries = object : AccountLists<DroppedSeries> by unused() {
            override suspend fun clear(accountKey: String) {
                calls += "clear dropped $accountKey"
            }
        },
        libraryVisits = object : AccountLists<LibraryVisit> by unused() {
            override suspend fun clear(accountKey: String) {
                calls += "clear visits $accountKey"
            }
        },
        playbackMemory = object : PlaybackMemoryRepository by unused() {
            override suspend fun clearLoudness(accountKey: String) {
                calls += "clear loudness $accountKey"
            }
        },
        seriesSounds = object : SeriesSoundsRepository by unused() {
            override suspend fun clear(accountKey: String) {
                calls += "clear sounds $accountKey"
            }
        },
        settingsSync = object : SettingsSync by unused() {
            override suspend fun forget(accountKey: String, isLast: Boolean) {
                calls += "forget sync $accountKey last $isLast"
            }
        },
    )

    @Test
    fun `退出后不留下搜索记录、没报成的进度、缺字体的记录和在重看的剧，改用排在最前面的另一个账号`() = runTest {
        signOut(xiaohong)
        val key = xiaohong.key
        assertEquals(
            listOf(
                "logout token-2",
                "clear searches $key",
                "clear stops $key",
                "clear fonts $key",
                "clear rewatches $key",
                "clear dropped $key",
                "clear visits $key",
                "clear loudness $key",
                "clear sounds $key",
                "forget sync $key last false",
                "leave $key next ${xiaoming.key}",
            ),
            calls,
        )
    }

    @Test
    fun `退出唯一的账号后没有可换的`() = runTest {
        saved.value = listOf(xiaoming)
        signOut(xiaoming)
        assertEquals(
            listOf("forget sync ${xiaoming.key} last true", "leave ${xiaoming.key} next null"),
            calls.takeLast(2),
        )
    }

    @Test
    fun `等服务器时离开了那一页，也做完`() = runTest {
        val answer = CompletableDeferred<Unit>()
        logoutAnswer = answer
        val job = launch { signOut(xiaohong) }
        runCurrent()
        job.cancel()
        answer.complete(Unit)
        job.join()
        assertEquals("leave ${xiaohong.key} next ${xiaoming.key}", calls.last())
    }
}
