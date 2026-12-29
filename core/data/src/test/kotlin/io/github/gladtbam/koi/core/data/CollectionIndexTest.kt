package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.CollectionContents
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerChange
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectionIndexTest {

    private val server = ServerInfo("server-1", "家里的服务器", "10.11.0", ServerType.JELLYFIN, "http://192.168.1.10:8096")
    private val koi = Session(server, userId = "user-1", userName = "koi", accessToken = "token-1")
    private val other = Session(server, userId = "user-2", userName = "家人", accessToken = "token-2")

    private val transformers = MediaItem(id = "c1", type = MediaType.FOLDER, name = "变形金刚（系列）")
    private val heroes = MediaItem(id = "c2", type = MediaType.FOLDER, name = "超级英雄")
    private val deleted = MediaItem(id = "c3", type = MediaType.FOLDER, name = "刚删掉的合集")

    /** 记下各接口读了几次；[gate] 不为空时合集列表等它完成才返回，模拟还在读。 */
    private class Service : MediaLibraryService by unused() {
        var collectionCalls = 0
        val contentCalls = mutableListOf<String>()
        var collections: ServerResult<List<MediaItem>> = ServerResult.Success(emptyList())
        val contents = mutableMapOf<String, ServerResult<List<String>>>()
        var gate: CompletableDeferred<Unit>? = null
        var contentGate: CompletableDeferred<Unit>? = null
        val items = mutableMapOf<String, MediaItem>()

        override suspend fun collections(session: Session): ServerResult<List<MediaItem>> {
            collectionCalls++
            gate?.await()
            return collections
        }

        override suspend fun collectionItemIds(session: Session, collectionId: String): ServerResult<List<String>> {
            contentCalls += collectionId
            contentGate?.await()
            return contents[collectionId] ?: ServerResult.Failure(ServerError.ITEM_NOT_FOUND)
        }

        override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> =
            ServerResult.Success(ids.mapNotNull(items::get))
    }

    private val service = Service().apply {
        collections = ServerResult.Success(listOf(transformers, heroes, deleted))
        contents["c1"] = ServerResult.Success(listOf("m1", "m2"))
        contents["c2"] = ServerResult.Success(listOf("m2", "m3"))
    }
    private var clock = 0L

    @Test
    fun `按条目查出包含它的合集，读不到的合集跳过`() = runTest {
        val index = CollectionIndex(service, backgroundScope) { clock }

        assertEquals(
            ServerResult.Success(
                listOf(
                    CollectionContents(transformers, listOf("m1", "m2")),
                    CollectionContents(heroes, listOf("m2", "m3")),
                ),
            ),
            index.collectionsContaining(koi, "m2"),
        )
        assertEquals(
            ServerResult.Success(listOf(CollectionContents(heroes, listOf("m2", "m3")))),
            index.collectionsContaining(koi, "m3"),
        )
        assertEquals(ServerResult.Success(emptyList<CollectionContents>()), index.collectionsContaining(koi, "m9"))
        assertEquals(1, service.collectionCalls)
        assertEquals(listOf("c1", "c2", "c3"), service.contentCalls.sorted())
    }

    @Test
    fun `下一部电影是同一个合集里排在后面的，先看小的合集`() = runTest {
        val index = CollectionIndex(service, backgroundScope) { clock }
        for (id in listOf("m1", "m2", "m3", "m4")) {
            service.items[id] = MediaItem(
                id = id,
                type = MediaType.MOVIE,
                name = id,
            )
        }
        service.items["s1"] = MediaItem(id = "s1", type = MediaType.SERIES, name = "合集里的剧集")
        service.contents["c1"] = ServerResult.Success(listOf("m1", "m2", "s1", "m3"))
        service.contents["c2"] = ServerResult.Success(listOf("m0", "m1", "m4", "m2", "m3"))

        assertEquals(ServerResult.Success(service.items["m2"]), index.nextMovie(koi, "m1"))
        // 中间的剧集跳过
        assertEquals(ServerResult.Success(service.items["m3"]), index.nextMovie(koi, "m2"))
        // 小合集里已经是最后一部，大合集里也是
        assertEquals(ServerResult.Success(null), index.nextMovie(koi, "m3"))
        // 只在大合集里
        assertEquals(ServerResult.Success(service.items["m2"]), index.nextMovie(koi, "m4"))
        assertEquals(ServerResult.Success(null), index.nextMovie(koi, "m9"))
    }

    @Test
    fun `建索引时不占满对服务器的请求`() = runTest {
        val index = CollectionIndex(service, backgroundScope) { clock }
        service.collections = ServerResult.Success(
            List(10) { MediaItem(id = "c$it", type = MediaType.FOLDER, name = "合集 $it") },
        )
        service.contentGate = CompletableDeferred()
        val result = async { index.collectionsContaining(koi, "m1") }
        runCurrent()

        assertEquals(CollectionIndex.CONCURRENCY, service.contentCalls.size)
        service.contentGate?.complete(Unit)
        result.await()
        assertEquals(10, service.contentCalls.size)
    }

    @Test
    fun `同时要时只建一次，用一阵子，过期或换账号后重建`() = runTest {
        val index = CollectionIndex(service, backgroundScope) { clock }
        service.gate = CompletableDeferred()
        val first = async { index.collectionsContaining(koi, "m1") }
        val second = async { index.collectionsContaining(koi, "m2") }
        runCurrent()
        service.gate?.complete(Unit)
        first.await()
        second.await()
        assertEquals(1, service.collectionCalls)

        clock += CollectionIndex.CACHE_MS - 1
        index.collectionsContaining(koi, "m1")
        assertEquals(1, service.collectionCalls)

        index.collectionsContaining(other, "m1")
        assertEquals(2, service.collectionCalls)

        clock += CollectionIndex.CACHE_MS
        index.collectionsContaining(other, "m1")
        assertEquals(3, service.collectionCalls)
    }

    private val movies = MediaLibrary("movies", "电影", LibraryType.MOVIES, image = null)
    private val boxSets = MediaLibrary("sets", "合集", LibraryType.COLLECTIONS, image = null)

    private fun changed(vararg ids: String, added: Boolean = false, libraries: Set<String> = emptySet()) =
        ServerChange.LibraryChanged(added, ids.toSet(), libraries)

    @Test
    fun `媒体库里动到合集时重建，别的变化不重建`() = runTest {
        val index = CollectionIndex(service, backgroundScope) { clock }
        val libraries = listOf(movies, boxSets)
        suspend fun rebuiltAfter(change: ServerChange.LibraryChanged): Boolean {
            index.collectionsContaining(koi, "m1")
            val before = service.collectionCalls
            index.onLibraryChanged(koi, change, libraries)
            index.collectionsContaining(koi, "m1")
            return service.collectionCalls > before
        }

        // 合集里加了一部、删掉了一个合集
        assertTrue(rebuiltAfter(changed("c1", "m9")))
        assertTrue(rebuiltAfter(changed("c3")))
        // 可能多了一个合集：在合集库里，不知道在哪个库里，或者在不认识的库里
        assertTrue(rebuiltAfter(changed(added = true, libraries = setOf("movies", "sets"))))
        assertTrue(rebuiltAfter(changed(added = true)))
        assertTrue(rebuiltAfter(changed(added = true, libraries = setOf("new"))))
        // 电影库里多了、改了几部
        assertFalse(rebuiltAfter(changed("m1", added = true, libraries = setOf("movies"))))
        assertFalse(rebuiltAfter(changed("m2", libraries = setOf("sets"))))
    }

    @Test
    fun `合集列表读不到或者令牌失效时失败，不留，下次重建`() = runTest {
        val index = CollectionIndex(service, backgroundScope) { clock }
        service.collections = ServerResult.Failure(ServerError.UNREACHABLE)
        assertEquals(ServerResult.Failure(ServerError.UNREACHABLE), index.collectionsContaining(koi, "m1"))

        service.collections = ServerResult.Success(listOf(transformers))
        service.contents["c1"] = ServerResult.Failure(ServerError.SESSION_EXPIRED)
        assertEquals(ServerResult.Failure(ServerError.SESSION_EXPIRED), index.collectionsContaining(koi, "m1"))

        service.contents["c1"] = ServerResult.Success(listOf("m1"))
        assertEquals(
            ServerResult.Success(listOf(CollectionContents(transformers, listOf("m1")))),
            index.collectionsContaining(koi, "m1"),
        )
        assertEquals(3, service.collectionCalls)
    }

    @Test
    fun `有合集这次没读到时先用着，过一会儿重建`() = runTest {
        val index = CollectionIndex(service, backgroundScope) { clock }
        service.contents["c2"] = ServerResult.Failure(ServerError.UNREACHABLE)
        assertEquals(ServerResult.Success(emptyList<CollectionContents>()), index.collectionsContaining(koi, "m3"))

        service.contents["c2"] = ServerResult.Success(listOf("m2", "m3"))
        clock += CollectionIndex.PARTIAL_CACHE_MS - 1
        assertEquals(ServerResult.Success(emptyList<CollectionContents>()), index.collectionsContaining(koi, "m3"))
        clock += 1
        assertEquals(
            ServerResult.Success(listOf(CollectionContents(heroes, listOf("m2", "m3")))),
            index.collectionsContaining(koi, "m3"),
        )
        assertEquals(2, service.collectionCalls)
    }

    @Test
    fun `一直读不到的合集只当一次临时的，之后照常用半小时`() = runTest {
        val index = CollectionIndex(service, backgroundScope) { clock }
        service.contents["c2"] = ServerResult.Failure(ServerError.UNKNOWN)
        index.collectionsContaining(koi, "m1")
        clock += CollectionIndex.PARTIAL_CACHE_MS
        index.collectionsContaining(koi, "m1")
        assertEquals(2, service.collectionCalls)

        clock += CollectionIndex.PARTIAL_CACHE_MS
        index.collectionsContaining(koi, "m1")
        assertEquals(2, service.collectionCalls)
        clock += CollectionIndex.CACHE_MS
        index.collectionsContaining(koi, "m1")
        assertEquals(3, service.collectionCalls)
    }
}
