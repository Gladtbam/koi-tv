package io.github.gladtbam.koi.server.emby

import android.util.Log
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.server.common.HTTP_FORBIDDEN
import io.github.gladtbam.koi.server.common.HTTP_UNAUTHORIZED
import io.github.gladtbam.koi.server.common.PUBLIC_INFO
import io.github.gladtbam.koi.server.common.answer
import io.github.gladtbam.koi.server.common.httpStatusError
import io.github.gladtbam.koi.server.common.isRefusedBeforeServer
import io.github.gladtbam.koi.server.common.toConnectionError
import io.github.gladtbam.koi.server.common.urlEncode
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** 请求失败时服务器给的状态码。 */
internal class EmbyStatusException(val status: Int, message: String) : IOException(message)

/** 拿到了回应，但不是预期的 JSON。 */
internal class EmbyContentException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** 请求 Emby 接口。地址都以 `…/emby` 结尾，接口路径接在后面。由 [EmbyModule] 创建，整个应用一个。 */
internal class EmbyHttp(
    private val client: OkHttpClient,
    val info: EmbyClientInfo,
    private val socketClient: OkHttpClient = client,
) {

    /**
     * 登录请求头。令牌也放在里面；服务器生成的转码地址里的令牌会被去掉，播放器请求视频和字幕时带这个头。
     * 请求头只能是 ASCII，电视常叫“客厅电视”，引号和逗号还会打乱服务器的解析，所以值要编码，见 [encode]。
     */
    fun authorization(token: String?): String = buildString {
        append("Emby Client=\"").append(encode(info.clientName))
        append("\", Device=\"").append(encode(info.deviceName))
        append("\", DeviceId=\"").append(encode(info.deviceId))
        append("\", Version=\"").append(encode(info.clientVersion)).append('"')
        if (token != null) append(", Token=\"").append(token).append('"')
    }

    /** 播放器直接请求视频、字幕和字体时带的请求头。 */
    fun playbackHeaders(session: Session): Map<String, String> = mapOf(
        AUTHORIZATION to authorization(session.accessToken),
        TOKEN to session.accessToken,
    )

    suspend fun get(session: Session, path: String, query: Map<String, Any?> = emptyMap()): String =
        send(session, "GET", path, query) { it.body.string() }

    /** 返回内容和服务器的时钟现在几点（Date 头）。 */
    suspend fun getDated(session: Session, path: String): Pair<String, String?> =
        send(session, "GET", path) { it.body.string() to it.header("Date") }

    /** 单独排队：同一台主机上默认只同时发 5 个，都在等换地址时，看哪个地址能用的请求就发不出去，见 AnotherAddress。 */
    private val checks = client.newBuilder().dispatcher(Dispatcher()).build()

    /** 不带令牌读 [baseUrl] 上的服务器的公开信息，返回跟着重定向最后到的地址和内容。 */
    suspend fun publicInfo(baseUrl: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val path = PUBLIC_INFO
        checks.newCall(request(baseUrl, "GET", path, token = null, query = emptyMap(), body = null))
            .answer { response ->
                if (!response.isSuccessful) throw EmbyStatusException(response.code, "GET $path → ${response.code}")
                response.request.url.toString() to response.body.string()
            }
    }

    suspend fun post(
        session: Session,
        path: String,
        body: String? = null,
        query: Map<String, Any?> = emptyMap(),
    ): String = send(session, "POST", path, query, body ?: "") { it.body.string() }

    /** 还没登录时，不带令牌。 */
    suspend fun post(baseUrl: String, path: String, body: String): String =
        send(baseUrl, "POST", path, token = null, body = body) { it.body.string() }

    suspend fun delete(session: Session, path: String, query: Map<String, Any?> = emptyMap()): String =
        send(session, "DELETE", path, query) { it.body.string() }

    /**
     * 打开一个 WebSocket，令牌同时放在请求头里。连接后没有读超时，靠 [pingIntervalSeconds] 发心跳发现断线。
     * [query] 里的值会出现在地址里，不要放日志。
     */
    fun webSocket(
        baseUrl: String,
        path: String,
        token: String,
        query: Map<String, Any?>,
        pingIntervalSeconds: Long,
        listener: WebSocketListener,
    ): WebSocket {
        val url = url(baseUrl, path, query) ?: throw EmbyContentException("地址不合法：$baseUrl$path")
        val request = Request.Builder()
            .url(url)
            .header(AUTHORIZATION, authorization(token))
            .header(TOKEN, token)
            .build()
        return socketClient.newBuilder()
            .pingInterval(pingIntervalSeconds, TimeUnit.SECONDS)
            .build()
            .newWebSocket(request, listener)
    }

    suspend fun bytes(session: Session, path: String, query: Map<String, Any?> = emptyMap()): ByteArray =
        send(session, "GET", path, query) { it.body.bytes() }

    private suspend fun <T> send(
        session: Session,
        method: String,
        path: String,
        query: Map<String, Any?> = emptyMap(),
        body: String? = null,
        content: (Response) -> T,
    ): T = send(session.server.baseUrl, method, path, session.accessToken, query, body, content)

    /** [content] 读回应时还要从网络收数据，也在 IO 线程上：调用方常在主线程。 */
    private suspend fun <T> send(
        baseUrl: String,
        method: String,
        path: String,
        token: String?,
        query: Map<String, Any?> = emptyMap(),
        body: String? = null,
        content: (Response) -> T,
    ): T = withContext(Dispatchers.IO) {
        client.newCall(request(baseUrl, method, path, token, query, body)).answer { response ->
            if (!response.isSuccessful) throw failure(response, baseUrl, "$method $path", token)
            content(response)
        }
    }

    /**
     * 带着令牌的请求回了 401 时，先弄清是不是前面的代理拒绝的，或者令牌还有效、只是没有做这件事的权限。
     * 这两种当作 403：401 会让账号退出登录。
     */
    private suspend fun failure(
        response: Response,
        baseUrl: String,
        what: String,
        token: String?,
    ): EmbyStatusException {
        val status = when {
            token == null || response.code != HTTP_UNAUTHORIZED -> response.code
            refusedBeforeServer(baseUrl) -> HTTP_FORBIDDEN
            else -> when (stillSignedIn(baseUrl, token)) {
                true -> HTTP_FORBIDDEN
                false -> HTTP_UNAUTHORIZED
                // 当作这次没连上：令牌真的失效了的话，下次请求时再退出
                null -> throw IOException("$what → 401，没能确认令牌还有没有效")
            }
        }
        return EmbyStatusException(status, "$what → $status")
    }

    /** 不带令牌读服务器的公开信息，看是不是连这个也不让，见 [isRefusedBeforeServer]。连不上时不知道，当作不是。 */
    suspend fun refusedBeforeServer(baseUrl: String): Boolean = try {
        publicInfo(baseUrl)
        false
    } catch (e: EmbyStatusException) {
        isRefusedBeforeServer(e.status)
    } catch (_: IOException) {
        false
    }

    /** 用 [token] 读一个只要登录了就能读的接口。没有这个接口时当作没有登录；连不上、服务器出错时不知道，返回 null。 */
    private suspend fun stillSignedIn(baseUrl: String, token: String): Boolean? = try {
        client.newCall(request(baseUrl, "GET", SIGNED_IN_ONLY, token, emptyMap(), body = null))
            .answer { if (it.code >= SERVER_ERRORS) null else it.isSuccessful }
    } catch (_: IOException) {
        null
    }

    private fun request(
        baseUrl: String,
        method: String,
        path: String,
        token: String?,
        query: Map<String, Any?>,
        body: String?,
    ): Request {
        val url = url(baseUrl, path, query) ?: throw EmbyContentException("地址不合法：$baseUrl$path")
        return Request.Builder()
            .url(url)
            .header(AUTHORIZATION, authorization(token))
            .apply { if (token != null) header(TOKEN, token) }
            .header("Accept", "application/json")
            .method(method, body?.toRequestBody(JSON_TYPE))
            .build()
    }

    companion object {
        const val AUTHORIZATION = "X-Emby-Authorization"
        const val TOKEN = "X-Emby-Token"

        /** 登录了就能读的，和权限无关。 */
        private const val SIGNED_IN_ONLY = "/System/Endpoint"

        /** 从这里起的状态码是服务器或者代理自己出了错。 */
        private const val SERVER_ERRORS = 500
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

        /** 接口地址；值为 null 的参数不发送。 */
        fun url(baseUrl: String, path: String, query: Map<String, Any?> = emptyMap()): HttpUrl? {
            val base = (baseUrl.trimEnd('/') + path).toHttpUrlOrNull() ?: return null
            return base.newBuilder().apply {
                query.forEach { (name, value) -> if (value != null) addQueryParameter(name, value.toString()) }
            }.build()
        }

        /** 百分号编码，服务器会还原。普通的 ASCII 字符和空格不变。 */
        internal fun encode(value: String): String = buildString {
            for (byte in value.encodeToByteArray()) {
                val code = byte.toInt() and 0xFF
                if (code in 0x20..0x7E && code.toChar() !in "%+\",") {
                    append(code.toChar())
                } else {
                    append('%').append(code.toString(16).uppercase().padStart(2, '0'))
                }
            }
        }
    }
}

/**
 * 调用 Emby 接口，把异常换成界面能显示的失败原因。取消协程的异常照常抛出。
 * 请求、读回应和解析 JSON 都在 IO 线程上做：调用方大多在主线程，回应大时在主线程读网络会被系统当成错误。
 *
 * @param unauthorized 服务器返回 401 时的含义：登录时是密码错误，已登录后是令牌失效。
 * @param notFound 服务器返回 404 时的含义：连接时说明这个地址上不是 Emby，已登录后一般是条目不存在。
 */
internal suspend fun <T> callEmby(
    tag: String,
    unauthorized: ServerError = ServerError.SESSION_EXPIRED,
    notFound: ServerError = ServerError.UNKNOWN,
    block: suspend () -> ServerResult<T>,
): ServerResult<T> = try {
    withContext(Dispatchers.IO) { block() }
} catch (e: CancellationException) {
    throw e
} catch (e: EmbyStatusException) {
    Log.w(tag, "调用 Emby 接口失败：${e.message}")
    ServerResult.Failure(httpStatusError(e.status, unauthorized, notFound))
} catch (e: SSLException) {
    Log.w(tag, "无法建立安全连接", e)
    ServerResult.Failure(ServerError.SECURE_CONNECTION_FAILED)
} catch (e: EmbyContentException) {
    Log.w(tag, "Emby 返回的内容不对", e)
    ServerResult.Failure(ServerError.UNKNOWN)
} catch (e: SerializationException) {
    Log.w(tag, "Emby 返回的数据无法解析", e)
    ServerResult.Failure(ServerError.UNKNOWN)
} catch (e: IllegalArgumentException) {
    Log.w(tag, "Emby 返回的数据无法解析", e)
    ServerResult.Failure(ServerError.UNKNOWN)
} catch (e: IOException) {
    Log.w(tag, "连不上 Emby 服务器", e)
    ServerResult.Failure(e.toConnectionError())
}

/** 这个用户自己的接口都在这下面。 */
internal val Session.userPath: String get() = "/Users/${urlEncode(userId)}"
