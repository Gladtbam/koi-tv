package io.github.gladtbam.koi.core.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStoreFactory
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataStoreSessionRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = ServerInfo(
        id = "server-1",
        name = "家里的服务器",
        version = "12.0.0",
        type = ServerType.JELLYFIN,
        baseUrl = "http://192.168.1.10:8096",
    )
    private val session = Session(server, userId = "user-1", userName = "小明", accessToken = "token-1")

    private fun file() = File(tmp.root, "sessions.json")

    private fun repository(scope: CoroutineScope, file: File = file()) = DataStoreSessionRepository(
        DataStoreFactory.create(serializer = StoredSessionsSerializer, scope = scope, produceFile = { file }),
    )

    @Test
    fun `没有登录时当前会话为空`() = runTest {
        assertNull(repository(backgroundScope).activeSession.first())
    }

    @Test
    fun `保存后能读到当前会话`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        assertEquals(session, repository.activeSession.first())
    }

    @Test
    fun `同一用户再次登录时替换旧会话`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        val renewed = session.copy(accessToken = "token-2")
        repository.setActive(renewed)
        assertEquals(renewed, repository.activeSession.first())

        // 旧令牌不能留在文件里
        repository.expire(renewed.key)
        assertNull(repository.activeSession.first())
    }

    @Test
    fun `退出登录后当前会话为空`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.expire(session.key)
        assertNull(repository.activeSession.first())
    }

    @Test
    fun `会话在重新打开文件后仍然存在`() = runTest {
        val firstScope = CoroutineScope(coroutineContext + Job())
        repository(firstScope).setActive(session)
        firstScope.coroutineContext[Job]!!.cancelAndJoin()

        assertEquals(session, repository(backgroundScope).activeSession.first())
    }

    private val other = Session(server, userId = "user-2", userName = "小红", accessToken = "token-3")

    @Test
    fun `可以保存多个账号并在其间切换`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.setActive(other)
        assertEquals(listOf(session, other), repository.sessions.first())
        assertEquals(other, repository.activeSession.first())

        repository.switchTo(session.key)
        assertEquals(session, repository.activeSession.first())

        // 没保存过的账号不能切换过去
        repository.switchTo("server-1/nobody")
        assertEquals(session, repository.activeSession.first())
    }

    @Test
    fun `删除当前账号时改用指定的账号`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.setActive(other)
        repository.remove(other.key, next = session.key)
        assertEquals(listOf(session), repository.sessions.first())
        assertEquals(session, repository.activeSession.first())
    }

    @Test
    fun `删除当前账号且没有指定下一个时回到未登录`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.setActive(other)
        repository.remove(other.key)
        assertNull(repository.activeSession.first())
        assertEquals(listOf(session), repository.sessions.first())
    }

    @Test
    fun `删除其他账号不影响当前账号`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.setActive(other)
        repository.remove(session.key, next = "server-1/nobody")
        assertEquals(other, repository.activeSession.first())
        assertEquals(listOf(other), repository.sessions.first())
    }

    @Test
    fun `令牌失效时只删失效的那个账号`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.setActive(other)
        repository.expire(other.key)
        assertNull(repository.activeSession.first())
        assertEquals(listOf(session), repository.sessions.first())
    }

    @Test
    fun `换了账号以后，旧账号的令牌失效不影响新账号`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.setActive(other)
        repository.expire(session.key)
        assertEquals(other, repository.activeSession.first())
        assertEquals(listOf(other), repository.sessions.first())
    }

    @Test
    fun `记下转码权限只改那个账号，不切换当前账号`() = runTest {
        val repository = repository(backgroundScope)
        val other = session.copy(userId = "user-2", userName = "小红", accessToken = "token-2")
        repository.setActive(other)
        repository.setActive(session)

        repository.update(other.key) { it.copy(permissions = PlaybackPermissions.NONE) }
        assertEquals(session, repository.activeSession.first())
        assertEquals(listOf(other.copy(permissions = PlaybackPermissions.NONE), session), repository.sessions.first())

        // 没有这个账号时什么也不做
        repository.update("server-1/没有这个人") { it.copy(permissions = PlaybackPermissions.ALL) }
        assertEquals(listOf(other.copy(permissions = PlaybackPermissions.NONE), session), repository.sessions.first())
    }

    @Test
    fun `重新登录同一账号时沿用记下的转码权限，直到读到新的`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.update(session.key) { it.copy(permissions = PlaybackPermissions.NONE) }

        val renewed = session.copy(accessToken = "token-2")
        repository.setActive(renewed)
        assertEquals(renewed.copy(permissions = PlaybackPermissions.NONE), repository.activeSession.first())

        repository.setActive(renewed.copy(permissions = PlaybackPermissions.ALL))
        assertEquals(PlaybackPermissions.ALL, repository.activeSession.first()?.permissions)
    }

    @Test
    fun `旧版本保存的会话没有转码权限，读出来为 null`() = runTest {
        val old = """{"sessions":[{"server":{"id":"server-1","name":"家里的服务器","version":"12.0.0",""" +
            """"type":"JELLYFIN","baseUrl":"http://192.168.1.10:8096"},"userId":"user-1","userName":"小明",""" +
            """"accessToken":"token-1"}],"activeKey":"server-1/user-1"}"""
        file().writeText(old)
        val read = repository(backgroundScope).activeSession.first()
        assertEquals(session, read)
        assertNull(read?.permissions)
    }

    @Test(expected = CorruptionException::class)
    fun `文件内容损坏时报告损坏而不是崩溃`() = runTest {
        StoredSessionsSerializer.readFrom("不是 JSON".byteInputStream())
    }

    @Test
    fun `会话的文字描述里不含令牌`() {
        assertFalse(session.toString().contains(session.accessToken))
    }
}
