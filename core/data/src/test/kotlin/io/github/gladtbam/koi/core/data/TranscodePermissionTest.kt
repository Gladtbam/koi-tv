package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStoreFactory
import io.github.gladtbam.koi.core.model.AccountInfo
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SyncPlayAccess
import io.github.gladtbam.koi.core.testing.unused
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TranscodePermissionTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = ServerInfo("server-1", "家里的服务器", "12.0.0", ServerType.JELLYFIN, "http://192.168.1.10:8096")
    private val xiaoming = Session(server, userId = "user-1", userName = "小明", accessToken = "token-1")
    private val xiaohong = Session(server, userId = "user-2", userName = "小红", accessToken = "token-2")

    /** 只实现读转码权限；记下每次读用的令牌。 */
    private class Service(private val answer: (Session) -> ServerResult<AccountInfo>) :
        PlaybackService by unused() {
        val asked = MutableStateFlow(emptyList<String>())

        override suspend fun account(session: Session): ServerResult<AccountInfo> {
            asked.update { it + session.accessToken }
            return answer(session)
        }
    }

    private val logged = mutableListOf<String>()

    private fun TestScope.repository() = SessionStores(
        DataStoreFactory.create(
            StoredSessionsSerializer,
            scope = backgroundScope,
            produceFile = { File(tmp.root, "sessions.json") },
        ),
    )

    @Test
    fun `打开 Koi 时读一次，存进会话`() = runTest {
        val sessions = repository()
        sessions.setActive(xiaoming)
        val service = Service { ServerResult.Success(video(false)) }
        val ready = readySession(sessions.activeSession)
        TranscodePermission(sessions, ready, service) { logged += it }.start(backgroundScope)
        runCurrent()
        // 还没有页面显示时不读
        assertEquals(emptyList<String>(), service.asked.value)

        ready.setForeground(true)
        assertEquals(false, sessions.activeSession.first { it?.permissions != null }?.permissions?.videoTranscoding)
    }

    @Test
    fun `从后台切回 Koi 时再读`() = runTest {
        val sessions = repository()
        sessions.setActive(xiaoming)
        var allowed = true
        val service = Service { ServerResult.Success(video(allowed)) }
        val ready = readySession(sessions.activeSession)
        TranscodePermission(sessions, ready, service) { logged += it }.start(backgroundScope)
        ready.setForeground(true)
        sessions.activeSession.first { it?.permissions?.videoTranscoding == true }

        // 在后台时管理员关掉了转码
        ready.setForeground(false)
        allowed = false
        delay(ReadySession.AWAY_AFTER_MS)
        ready.setForeground(true)
        assertEquals(
            false,
            sessions.activeSession.first { it?.permissions?.videoTranscoding == false }?.permissions?.videoTranscoding,
        )
        assertEquals(listOf("token-1", "token-1"), service.asked.value)
    }

    @Test
    fun `切换账号、重新登录时再读，只是记下权限时不读`() = runTest {
        val sessions = repository()
        sessions.setActive(xiaohong)
        sessions.setActive(xiaoming)
        val service = Service { ServerResult.Success(video(it.userId == "user-1")) }
        val ready = readySession(sessions.activeSession)
        TranscodePermission(sessions, ready, service) { logged += it }.start(backgroundScope)
        ready.setForeground(true)
        sessions.activeSession.first { it?.permissions?.videoTranscoding == true }

        sessions.switchTo(xiaohong.key)
        assertEquals(
            false,
            sessions.activeSession
                .first { it?.key == xiaohong.key && it.permissions != null }?.permissions?.videoTranscoding,
        )

        sessions.setActive(xiaoming.copy(accessToken = "token-3"))
        service.asked.first { it.size == 3 }
        // 记下权限后会话变了，但没有因此再读
        assertEquals(listOf("token-1", "token-2", "token-3"), service.asked.value)
    }

    @Test
    fun `头像一起存，服务器上去掉以后也跟着去掉`() = runTest {
        val sessions = repository()
        sessions.setActive(xiaoming)
        var path: String? = "/UserImage?userId=user-1&tag=1"
        val permission =
            TranscodePermission(
                sessions,
                readySession(sessions.activeSession),
                Service { ServerResult.Success(video(true, path)) },
            ) { logged += it }

        permission.refresh(xiaoming)
        assertEquals(
            "http://192.168.1.10:8096/UserImage?userId=user-1&tag=1",
            sessions.activeSession.first()?.avatar?.url,
        )
        // 重新登录时还不知道头像，沿用记下的
        sessions.setActive(xiaoming.copy(accessToken = "token-2"))
        assertEquals(path, sessions.activeSession.first()?.avatarPath)

        path = null
        permission.refresh(xiaoming)
        assertEquals(null, sessions.activeSession.first()?.avatar)
    }

    @Test
    fun `读不到时保留上次的结果`() = runTest {
        val sessions = repository()
        sessions.setActive(xiaoming.copy(permissions = PlaybackPermissions.ALL))
        val permission =
            TranscodePermission(
                sessions,
                readySession(sessions.activeSession),
                Service { ServerResult.Failure(ServerError.UNREACHABLE) },
            ) { logged += it }

        permission.refresh(xiaoming)
        assertEquals(PlaybackPermissions.ALL, sessions.activeSession.first()?.permissions)
        assertEquals(1, logged.size)
    }

    @Test
    fun `一时连不上时过一会儿再读，登录失效就不再试`() = runTest {
        val sessions = repository()
        sessions.setActive(xiaoming)
        val answers = ArrayDeque<ServerResult<AccountInfo>>(
            listOf(
                ServerResult.Failure(ServerError.UNREACHABLE),
                ServerResult.Failure(ServerError.UNREACHABLE),
                ServerResult.Success(video(true)),
            ),
        )
        val service = Service { answers.removeFirst() }
        val ready = readySession(sessions.activeSession)
        TranscodePermission(sessions, ready, service) { logged += it }.start(backgroundScope)
        ready.setForeground(true)

        assertEquals(SyncPlayAccess.JOIN, sessions.activeSession.first { it?.syncPlay != null }?.syncPlay)
        assertEquals(3, service.asked.value.size)

        answers += ServerResult.Failure(ServerError.SESSION_EXPIRED)
        sessions.setActive(xiaoming.copy(accessToken = "token-2"))
        service.asked.first { it.size == 4 }
        delay(TranscodePermission.RETRY_MAX_MS)
        assertEquals(4, service.asked.value.size)
    }

    @Test
    fun `是不是管理员一起存，不再是时改回来，重新登录时先留着`() = runTest {
        val sessions = repository()
        sessions.setActive(xiaoming)
        var administrator = true
        val service = Service { ServerResult.Success(video(true).copy(administrator = administrator)) }
        val permission = TranscodePermission(sessions, readySession(sessions.activeSession), service) { logged += it }
        permission.refresh(xiaoming)
        assertEquals(true, sessions.activeSession.first()?.administrator)

        sessions.setActive(xiaoming.copy(accessToken = "token-3"))
        assertEquals(true, sessions.activeSession.first()?.administrator)

        administrator = false
        permission.refresh(xiaoming)
        assertEquals(false, sessions.activeSession.first()?.administrator)
    }

    @Test
    fun `服务器连流都不肯给时记下`() = runTest {
        val sessions = repository()
        sessions.setActive(xiaoming.copy(permissions = PlaybackPermissions.ALL))
        TranscodePermission(
            sessions,
            readySession(sessions.activeSession),
            Service {
                error("不该读")
            },
        ) { logged += it }.denied(xiaoming)

        assertEquals(PlaybackPermissions.NONE, sessions.activeSession.first()?.permissions)
    }

    private companion object {
        /** 只有视频转码权限有变化。 */
        fun video(allowed: Boolean, avatarPath: String? = null) = AccountInfo(
            PlaybackPermissions(remux = true, videoTranscoding = allowed, audioTranscoding = true),
            avatarPath,
            SyncPlayAccess.JOIN,
        )
    }
}
