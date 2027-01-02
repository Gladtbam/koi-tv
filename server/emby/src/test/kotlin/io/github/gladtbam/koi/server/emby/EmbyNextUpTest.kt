package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

/** Emby 不能按时间筛“接下来”，由 Koi 从最近看过的单集里找。 */
class EmbyNextUpTest {

    private val session =
        Session(ServerInfo("bef2", "Emby", "4.10.3.0", ServerType.EMBY, "https://nas/emby"), "u1", "koi", "token")

    /** 最近看过的单集：剧的 ID 和时间，近的在前。 */
    private var watched = listOf<Pair<String, String?>>()
    private val nextUp =
        listOf("a", "b", "c").joinToString(",") { """{"Id":"$it-next","Type":"Episode","SeriesId":"$it"}""" }

    private val library = EmbyHomeLibrary(
        EmbyHttp(
            OkHttpClient.Builder().addInterceptor { chain ->
                val url = chain.request().url
                val items = if (url.encodedPath.endsWith("/NextUp")) {
                    nextUp
                } else {
                    val start = url.queryParameter("StartIndex")!!.toInt()
                    starts += start
                    if (start >= failsFrom) throw IOException("断开了")
                    val page = watched.drop(start).take(url.queryParameter("Limit")!!.toInt())
                    page.withIndex().joinToString(",") { (index, one) ->
                        val date = one.second?.let { ""","UserData":{"LastPlayedDate":"$it"}""" }.orEmpty()
                        """{"Id":"e$index","Type":"Episode","SeriesId":"${one.first}"$date}"""
                    }
                }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("""{"Items":[$items]}""".toResponseBody()).build()
            }.build(),
            EmbyClientInfo("Koi", "1", "dev") { "TV" },
        ),
    )

    /** 各次从第几集开始读的最近看过的，从哪里开始读不到。 */
    private val starts = mutableListOf<Int>()
    private var failsFrom = Int.MAX_VALUE

    private val since = Instant.parse("2026-12-01T00:00:00Z")

    private fun listed(since: Instant?) = runBlocking {
        (library.nextUp(session, 12, since) as ServerResult.Success).value.map { it.id }
    }

    @Test
    fun `在那以后没看过的剧不列，没有时间的也不列`() {
        watched = listOf("a" to "2026-12-20T00:00:00.0000000Z", "b" to "2026-11-30T23:59:59.0000000Z", "c" to null)
        assertEquals(listOf("a-next"), listed(since))
        assertEquals(listOf("a-next", "b-next", "c-next"), listed(null))
    }

    @Test
    fun `看得多时往前多读几页`() {
        val recent = "2026-12-20T00:00:00.0000000Z"
        watched = List(500) { "a" to recent } + ("b" to recent) + ("c" to "2026-11-01T00:00:00.0000000Z")
        assertEquals(listOf("a-next", "b-next"), listed(since))
        assertEquals(listOf(0, 200, 400), starts)
    }

    @Test
    fun `列出的剧都找到了就不再往前读`() {
        watched = List(3_000) { listOf("a", "b", "c")[it % 3] to "2026-12-20T00:00:00.0000000Z" }
        assertEquals(listOf("a-next", "b-next", "c-next"), listed(since))
        assertEquals(listOf(0), starts)
    }

    @Test
    fun `最近看过的读不到时照样列出来`() {
        watched = List(500) { "a" to "2026-12-20T00:00:00.0000000Z" }
        for (from in listOf(0, 200)) {
            failsFrom = from
            assertEquals(listOf("a-next", "b-next", "c-next"), listed(since))
        }
    }

    @Test
    fun `看得太多、没读到那么早时，没找到的剧也列着`() {
        watched = List(3_000) { "a" to "2026-12-20T00:00:00.0000000Z" }
        assertEquals(listOf("a-next", "b-next", "c-next"), listed(since))
    }
}
