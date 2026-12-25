package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaLibrariesTest {

    private val server = ServerInfo("server-1", "家里的服务器", "10.11.0", ServerType.JELLYFIN, "http://192.168.1.10:8096")
    private val koi = Session(server, userId = "user-1", userName = "koi", accessToken = "token-1")
    private val movies = MediaLibrary("movies", "电影", LibraryType.MOVIES, image = null)

    /** 记下读了几次；[gate] 不为空时等它完成才返回，模拟还在读。 */
    private class Service : MediaLibraryService by unused() {
        var calls = 0
        var answer: ServerResult<List<MediaLibrary>> = ServerResult.Success(emptyList())
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>> {
            calls++
            gate?.await()
            return answer
        }
    }

    private val service = Service().apply { answer = ServerResult.Success(listOf(movies)) }
    private var clock = 0L

    @Test
    fun `首页和导航同时要时只读一次`() = runTest {
        val libraries = MediaLibraries(service, backgroundScope) { clock }
        service.gate = CompletableDeferred()
        val home = async { libraries.get(koi) }
        val navigation = async { libraries.get(koi) }
        runCurrent()
        assertEquals(1, service.calls)

        service.gate?.complete(Unit)
        assertEquals(ServerResult.Success(listOf(movies)), home.await())
        assertEquals(ServerResult.Success(listOf(movies)), navigation.await())
        assertEquals(1, service.calls)
    }

    @Test
    fun `读到的结果用一阵子，过期后重读`() = runTest {
        val libraries = MediaLibraries(service, backgroundScope) { clock }
        libraries.get(koi)
        clock += MediaLibraries.CACHE_MS - 1
        libraries.get(koi)
        assertEquals(1, service.calls)

        clock += 1
        libraries.get(koi)
        assertEquals(2, service.calls)
    }

    @Test
    fun `读取失败不留，下次重读`() = runTest {
        val libraries = MediaLibraries(service, backgroundScope) { clock }
        service.answer = ServerResult.Failure(ServerError.UNREACHABLE)
        assertEquals(ServerResult.Failure(ServerError.UNREACHABLE), libraries.get(koi))

        service.answer = ServerResult.Success(listOf(movies))
        assertEquals(ServerResult.Success(listOf(movies)), libraries.get(koi))
        assertEquals(2, service.calls)
    }

    @Test
    fun `重新登录后重读`() = runTest {
        val libraries = MediaLibraries(service, backgroundScope) { clock }
        libraries.get(koi)
        libraries.get(koi.copy(accessToken = "token-2"))
        assertEquals(2, service.calls)
    }

    @Test
    fun `服务器上的内容变了时丢掉，下次重读，正在等的照样拿到结果`() = runTest {
        val libraries = MediaLibraries(service, backgroundScope) { clock }
        assertNull(libraries.drop(koi))
        service.gate = CompletableDeferred()
        val waiting = async { libraries.get(koi) }
        runCurrent()
        assertNull(libraries.drop(koi))
        service.gate?.complete(Unit)
        assertEquals(ServerResult.Success(listOf(movies)), waiting.await())

        libraries.get(koi)
        assertEquals(2, service.calls)
        assertEquals(listOf(movies), libraries.drop(koi))
        libraries.get(koi)
        assertEquals(3, service.calls)
    }

    @Test
    fun `要的一方离开页面，读取照样做完，别的页面接着用`() = runTest {
        val libraries = MediaLibraries(service, backgroundScope) { clock }
        service.gate = CompletableDeferred()
        val leaving = launch { libraries.get(koi) }
        runCurrent()
        leaving.cancel()

        service.gate?.complete(Unit)
        assertEquals(ServerResult.Success(listOf(movies)), libraries.get(koi))
        assertEquals(1, service.calls)
    }
}
