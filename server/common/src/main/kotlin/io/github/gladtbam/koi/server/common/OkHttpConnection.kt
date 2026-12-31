package io.github.gladtbam.koi.server.common

import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * 用 OkHttp 发请求的 [HttpURLConnection]，播放器和下载原来怎么用系统的，就怎么用它。
 * 只支持 GET：Koi 用 HttpURLConnection 时只有 GET。
 */
internal class OkHttpConnection(url: URL, private val client: OkHttpClient) : HttpURLConnection(url) {
    private val lock = Any()

    /** 别的线程用 [disconnect] 让它停下。 */
    @Volatile
    private var call: Call? = null

    @Volatile
    private var disconnected = false
    private var response: Response? = null
    private var failure: IOException? = null

    override fun connect() {
        response()
    }

    private fun response(): Response = synchronized(lock) {
        response?.let { return it }
        failure?.let { throw it }
        val request = try {
            Request.Builder().url(url).apply {
                for ((name, values) in requestProperties) values.forEach { addHeader(name, it) }
            }.build()
        } catch (e: IllegalArgumentException) {
            // 比如端口超出范围，系统的在这里也是 IOException
            throw IOException(e)
        }
        connected = true
        val call = client.newBuilder()
            .connectTimeout(connectTimeout.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(readTimeout.toLong(), TimeUnit.MILLISECONDS)
            .followRedirects(instanceFollowRedirects)
            .build()
            .newCall(request)
        this.call = call
        if (disconnected) call.cancel()
        try {
            call.execute().also { response = it }
        } catch (e: IOException) {
            failure = e
            throw e
        }
    }

    /** 没有响应时和系统的一样当作没有请求头，不抛异常。 */
    private fun responseOrNull(): Response? = try {
        response()
    } catch (_: IOException) {
        null
    }

    override fun getResponseCode(): Int = response().code

    override fun getResponseMessage(): String = response().message

    override fun getHeaderField(name: String?): String? = name?.let { responseOrNull()?.header(it) }

    override fun getHeaderField(n: Int): String? = responseOrNull()?.headers?.takeIf { n in 0 until it.size }?.value(n)

    override fun getHeaderFieldKey(n: Int): String? =
        responseOrNull()?.headers?.takeIf { n in 0 until it.size }?.name(n)

    override fun getHeaderFields(): Map<String, List<String>> = responseOrNull()?.headers?.toMultimap().orEmpty()

    override fun getInputStream(): InputStream {
        val response = response()
        when {
            response.code < HTTP_BAD_REQUEST -> return response.body.byteStream()
            response.code == HTTP_NOT_FOUND || response.code == HTTP_GONE -> throw FileNotFoundException()
            else -> throw IOException("HTTP ${response.code}")
        }
    }

    override fun getErrorStream(): InputStream? = response?.takeIf { it.code >= HTTP_BAD_REQUEST }?.body?.byteStream()

    override fun usingProxy(): Boolean = false

    override fun disconnect() {
        disconnected = true
        // 先取消：直接关的话，OkHttp 会试着把剩下的读完
        call?.cancel()
    }
}
