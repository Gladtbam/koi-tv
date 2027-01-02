package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.testing.testSession
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbyHttpCancelTest {
    private val reading = CompletableDeferred<Unit>()
    private val cancelled = CountDownLatch(1)

    /** 只给了响应头，内容一直不来，直到请求被取消。 */
    private val stuck = object : ForwardingSource(Buffer()) {
        override fun read(sink: Buffer, byteCount: Long): Long {
            reading.complete(Unit)
            cancelled.await(10, TimeUnit.SECONDS)
            throw IOException("Canceled")
        }
    }

    private val http = EmbyHttp(
        OkHttpClient.Builder()
            .eventListener(
                object : EventListener() {
                    override fun canceled(call: Call) = cancelled.countDown()
                },
            )
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(stuck.buffer().asResponseBody(null, -1))
                    .build()
            }
            .build(),
        EmbyClientInfo("Koi", "1", "dev") { "TV" },
    )

    @Test
    fun `离开页面时还在读内容，马上断开`() = runBlocking {
        val job = launch(Dispatchers.Default) { http.get(testSession, "/Items") }
        withTimeout(5_000) {
            reading.await()
            job.cancelAndJoin()
        }
        assertTrue(cancelled.await(0, TimeUnit.SECONDS))
    }

    @Test
    fun `取消了的不当作连不上服务器`() = runBlocking {
        val results = mutableListOf<ServerResult<String>>()
        val job = launch(Dispatchers.Default) {
            results += callEmby("test") { ServerResult.Success(http.get(testSession, "/Items")) }
        }
        withTimeout(5_000) {
            reading.await()
            job.cancelAndJoin()
        }
        assertEquals(emptyList<ServerResult<String>>(), results)
    }
}
