package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.LibraryRequests
import java.util.Collections
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

/** 每个列表向服务器请求什么，和 `emby-requests.txt` 逐字比对。参数拼错时服务器不报错，只会给出不对的列表。 */
class EmbyRequestsTest {

    private val session = Session(
        server = ServerInfo("bef2", "Emby", "4.10.3.0", ServerType.EMBY, "https://nas/emby"),
        userId = "99",
        userName = "koi",
        accessToken = "token",
    )

    private val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private val http = EmbyHttp(
        OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            val query = url.queryParameterNames.sorted().joinToString("&") { name ->
                "$name=${url.queryParameterValues(name).joinToString("|")}"
            }
            requests += "${chain.request().method} ${url.encodedPath} $query".trim()
            val body = if (ARRAYS.any(url.encodedPath::endsWith)) {
                "[]"
            } else {
                """{"Items":[{"Id":"7","Type":"Episode"},{"Id":"8","Type":"Episode"}],"TotalRecordCount":2}"""
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build(),
        EmbyClientInfo("Koi", "1", "dev") { "TV" },
    )

    private val library = LibraryRequests(session) { "$it" }

    @Test
    fun `请求的地址和参数`() {
        val actual = library.record(EmbyLibraryService(http), requests)
        val expected = checkNotNull(javaClass.getResource("/emby-requests.txt")).readText().trim()
        assertEquals(expected, actual)
    }

    @Test
    fun `每个接口都记了请求`() = assertEquals(emptySet<String>(), library.missing())

    private companion object {
        /** 直接返回数组的接口。 */
        val ARRAYS = listOf("/Latest", "/LocalTrailers", "/SpecialFeatures")
    }
}
