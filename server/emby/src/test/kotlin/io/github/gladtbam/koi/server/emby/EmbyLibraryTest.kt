package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

class EmbyLibraryTest {

    private val session = Session(
        server = ServerInfo("bef2", "Emby", "4.10.3.0", ServerType.EMBY, "https://nas/emby"),
        userId = "u1",
        userName = "koi",
        accessToken = "secret-token",
    )

    /** 记下请求的地址，回一个只有一部电影的列表。 */
    private val requests = mutableListOf<HttpUrl>()

    private val service = EmbyLibraryService(
        EmbyHttp(
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    requests += chain.request().url
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(ITEMS.toResponseBody("application/json".toMediaType()))
                        .build()
                }
                .build(),
            EmbyClientInfo("Koi", "0.1.0", "dev1", "TV"),
        ),
    )

    @Test
    fun `卡片列表请求年份，卡片上显示得出来`() = runBlocking {
        val result = service.favorites(session, limit = 10)

        assertEquals("ProductionYear", requests.single().queryParameter("Fields"))
        val item = (result as ServerResult.Success).value.single()
        assertEquals(MediaType.MOVIE, item.type)
        assertEquals(2019, item.productionYear)
    }

    @Test
    fun `单集列表另外要简介时也带上年份`() = runBlocking {
        service.episodes(session, seriesId = "s1", seasonId = "season1")

        assertEquals(setOf("ProductionYear", "Overview"), requests.single().queryParameter("Fields")!!.split(',').toSet())
    }

    @Test
    fun `屏保的随机背景图也带年份`() = runBlocking {
        service.randomBackdrops(session, limit = 30)

        assertEquals("ProductionYear", requests.single().queryParameter("Fields"))
        assertEquals("Random", requests.single().queryParameter("SortBy"))
    }

    private companion object {
        const val ITEMS = """{"Items":[{"Id":"m1","Name":"某部电影","Type":"Movie","ProductionYear":2019,""" +
            """"BackdropImageTags":["b1"],"ImageTags":{"Primary":"p1"}}],"TotalRecordCount":1}"""
    }
}
