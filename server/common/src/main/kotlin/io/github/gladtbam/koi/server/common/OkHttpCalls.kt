package io.github.gladtbam.koi.server.common

import java.io.IOException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response

/** 等 OkHttp 的请求有回应；协程取消时取消请求。 */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(
        object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                continuation.resume(response) { _, value, _ -> value.close() }
            }
        },
    )
}

/** 等 OkHttp 的请求有了回应，用 [read] 读它；协程取消时，不管在等还是正在读内容都马上断开。 */
suspend fun <T> Call.answer(read: suspend (Response) -> T): T = coroutineScope {
    val response = await()
    val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            // 已经读完的请求，取消它没有影响
            this@answer.cancel()
        }
    }
    try {
        response.use { read(it) }
    } catch (e: IOException) {
        // 是上面断开的：照取消算。不然调用方以为连不上服务器，页面已经在读别的了还会显示出错
        ensureActive()
        throw e
    } finally {
        watcher.cancel()
    }
}
