package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.FacetCount
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.testing.LibraryRequests
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.model.api.UpdateUserItemDataDto
import org.junit.Assert.assertEquals
import org.junit.Test

/** 每个列表向服务器请求什么，和 `jellyfin-requests.txt` 逐字比对。参数拼错时服务器不报错，只会给出不对的列表。 */
class JellyfinRequestsTest {

    private fun id(number: Int) = "00000000-0000-0000-0000-%012d".format(number)

    private val session = Session(
        server = ServerInfo(
            id = "server",
            name = "NAS",
            version = "10.11.0",
            baseUrl = "http://nas",
            type = ServerType.JELLYFIN,
        ),
        userId = id(99),
        userName = "koi",
        accessToken = "token",
    )

    @Test
    fun `请求的地址和参数`() {
        val api = FakeJellyfinApi { path ->
            if (ARRAYS.any(path::endsWith)) {
                "[]"
            } else {
                """{"Items":[{"Id":"${id(7)}","Type":"Episode"},{"Id":"${id(8)}","Type":"Episode"}],""" +
                    """"TotalRecordCount":2,"StartIndex":0}"""
            }
        }
        val service = JellyfinLibraryService(api.clients)
        val actual = LibraryRequests(session, ::id).record(service, api.requests)

        val expected = checkNotNull(javaClass.getResource("/jellyfin-requests.txt")).readText().trim()
        assertEquals(expected, actual)
    }

    @Test
    fun `移出继续观看是把上次的位置清零，别的不动`() {
        val api = FakeJellyfinApi { "{}" }
        runBlocking { JellyfinLibraryService(api.clients).removeFromResume(session, id(6)) }
        assertEquals(listOf(UpdateUserItemDataDto(playbackPositionTicks = 0)), api.bodies.toList())
    }

    @Test
    fun `每个接口都记了请求`() = assertEquals(emptySet<String>(), LibraryRequests(session, ::id).missing())

    @Test
    fun `每一类有多少部由库里的作品数出来，ID 和详情页上的一样`() {
        val api = FakeJellyfinApi {
            """{"Items":[{"GenreItems":[{"Id":"${id(1)}","Name":"喜剧"}],"Studios":[{"Id":"${id(3)}","Name":"某公司"}]},""" +
                """{"GenreItems":[{"Id":"${id(1)}","Name":"喜剧"},{"Id":"${id(2)}","Name":"动作"}],"Studios":[]},{}]}"""
        }
        val counts = runBlocking { JellyfinLibraryService(api.clients).facetCounts(session, id(9), BrowseKind.MOVIES) }
        assertEquals(
            listOf(
                FacetCount(TitleFacet(TitleFacet.Kind.GENRE, id(1), "喜剧"), 2),
                FacetCount(TitleFacet(TitleFacet.Kind.STUDIO, id(3), "某公司"), 1),
                FacetCount(TitleFacet(TitleFacet.Kind.GENRE, id(2), "动作"), 1),
            ),
            (counts as ServerResult.Success).value,
        )
    }

    @Test
    fun `按 ID 读很多条目时分几次读，顺序不变`() {
        val api =
            FakeJellyfinApi {
                "{\"Items\":[{\"Id\":\"${id(7)}\",\"Type\":\"Movie\"},{\"Id\":\"${id(150)}\",\"Type\":\"Movie\"}]," +
                    "\"TotalRecordCount\":2,\"StartIndex\":0}"
            }
        val ids = (250 downTo 1).map(::id)
        val result = runBlocking { JellyfinLibraryService(api.clients).itemsByIds(session, ids + id(7)) }
        assertEquals(listOf(100, 100, 50), api.requests.map { it.split("ids=").size - 1 })
        assertEquals(listOf(id(150), id(7)), (result as ServerResult.Success).value.map { it.id })
    }

    private companion object {
        /** 直接返回数组的接口。 */
        val ARRAYS = listOf("/Latest", "/LocalTrailers", "/SpecialFeatures")
    }
}
