package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.defaultServerPort
import io.github.gladtbam.koi.core.model.losesEncryption
import java.util.Locale
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 服务器的时间单位是 100 纳秒（.NET 的 tick），一毫秒是 10000 个。 */
const val TICKS_PER_MILLISECOND = 10_000L

/** 服务器的 HTTP 状态码换成失败原因。401、404 的含义看在做什么，由调用方给出。 */
fun httpStatusError(status: Int, unauthorized: ServerError, notFound: ServerError): ServerError = when (status) {
    HTTP_UNAUTHORIZED -> unauthorized
    HTTP_NOT_FOUND -> notFound
    in GATEWAY_ERRORS -> ServerError.SERVER_DOWN
    else -> ServerError.UNKNOWN
}

/** 反向代理说后面的服务器没有回应：502 到 504，还有 Cloudflare 自己的几个。Jellyfin 正在启动时自己也回 503。 */
private val GATEWAY_ERRORS = setOf(502, 503, 504, 520, 521, 522, 523, 524, 530)

/**
 * 还没登录、只读服务器的公开信息时回了 [status]，说明这个地址上回应的不是服务器：公开信息谁都能读，
 * 只有它前面的代理会说没登录、不允许。
 */
fun isRefusedBeforeServer(status: Int): Boolean = status == HTTP_UNAUTHORIZED || status == HTTP_FORBIDDEN

const val HTTP_UNAUTHORIZED = 401
const val HTTP_FORBIDDEN = 403
const val HTTP_NOT_FOUND = 404

/**
 * 去掉地址里的令牌参数，令牌改放在请求头里。Jellyfin 用 ApiKey（旧版 api_key），
 * Emby 用 api_key，也可能写成 ApiKey 或 X-Emby-Token。其余参数原样保留。
 */
fun withoutToken(path: String): String {
    val query = path.substringAfter('?', missingDelimiterValue = "")
    if (query.isEmpty()) return path
    val kept = query.split('&').filterNot { parameter ->
        val name = parameter.substringBefore('=')
        TOKEN_PARAMETERS.any { it.equals(name, ignoreCase = true) }
    }
    val base = path.substringBefore('?')
    return if (kept.isEmpty()) base else "$base?${kept.joinToString("&")}"
}

private val TOKEN_PARAMETERS = listOf("ApiKey", "api_key", "X-Emby-Token")

/** 外挂字幕给播放器的格式；Koi 不支持的（比如 VobSub）返回 null。 */
fun externalSubtitleFormat(codec: String?): String? = when (codec?.lowercase(Locale.ROOT)) {
    "ass" -> "ass"
    "ssa" -> "ssa"
    "subrip", "srt" -> "srt"
    "webvtt", "vtt" -> "vtt"
    "pgssub", "pgs", "hdmv_pgs_subtitle", "sup" -> "sup"
    else -> null
}

/** 音轨、字幕的语言：空的和 und（未定义）当作没有。 */
fun trackLanguage(language: String?): String? =
    language?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }

/** 音轨、字幕的标题：空的当作没有。 */
fun trackTitle(title: String?): String? = title?.takeIf { it.isNotBlank() }

/** 章节按开始时间排好、去掉同一时刻的重复；只有一个章节时等于没有章节。 */
fun List<Chapter>.normalizedChapters(): List<Chapter> {
    val chapters = sortedBy { it.startMillis }.distinctBy { it.startMillis }
    return if (chapters.size <= 1) emptyList() else chapters
}

/** 写了协议的 [address]，没写端口时再加上默认端口的那个，见 [defaultServerPort]。 */
fun withDefaultPort(address: String): List<String> {
    val scheme = address.substringBefore("://", missingDelimiterValue = "").lowercase(Locale.ROOT)
    val port = defaultServerPort(scheme) ?: return listOf(address)
    val rest = address.substringAfter("://")
    val authority = rest.substringBefore('/')
    if (Regex(":\\d+$").containsMatchIn(authority)) return listOf(address)
    return listOf(address, "$scheme://$authority:$port${rest.removePrefix(authority)}")
}

/**
 * 同时检查几个候选地址，见 [ServerAuthenticator.checkAddress]。[serverAt] 不带令牌，返回那里的是哪台服务器。
 * 有一个是要找的就行；都不是时，只要有一个有别的回应就算是别的服务器。
 */
suspend fun checkCandidates(
    serverId: String,
    candidates: List<String>,
    serverAt: suspend (address: String) -> ServerResult<ServerAt>,
): AddressCheck = coroutineScope {
    val checks = candidates.map { address ->
        async {
            when (val result = serverAt(address)) {
                is ServerResult.Success ->
                    if (result.value.id == serverId) {
                        result.value.reachedFrom(address)
                    } else {
                        AddressCheck.OtherServer
                    }
                is ServerResult.Failure ->
                    if (result.error.isNoAnswer(address)) AddressCheck.NoAnswer else AddressCheck.OtherServer
            }
        }
    }
    val results = checks.map { check ->
        val result = check.await()
        if (result is AddressCheck.Found || result is AddressCheck.Moved) {
            checks.forEach { it.cancel() }
            return@coroutineScope result
        }
        result
    }
    if (AddressCheck.OtherServer in results) AddressCheck.OtherServer else AddressCheck.NoAnswer
}

/** 某个地址上的服务器。[address] 是跟着重定向最后到的地址，没被转走时和请求的相同。 */
class ServerAt(val id: String?, val address: String)

/** 从 [requested] 找到了要找的服务器。只跟着换协议、端口和路径，换了主机的要先问用户。 */
private fun ServerAt.reachedFrom(requested: String): AddressCheck = when {
    address == requested -> AddressCheck.Found(address)
    // 改用以后令牌就要明文发送：同一个主机也不能悄悄改，换了主机的也不建议用户改
    losesEncryption(requested, address) -> AddressCheck.NoAnswer
    sameHost(address, requested) -> AddressCheck.Found(address, redirected = true)
    else -> AddressCheck.Moved(address)
}

internal fun sameHost(a: String, b: String): Boolean {
    val host = a.toHttpUrlOrNull()?.host ?: return false
    return host == b.toHttpUrlOrNull()?.host
}

/** 请求 [baseUrl] 加 [path] 最后到了 [finalUrl]：没被转走时就是 [baseUrl]，转走了就去掉末尾的 [path]；转到别的页面上时不管。 */
fun redirectedBase(baseUrl: String, finalUrl: String, path: String): String = finalUrl.substringBefore('?').takeIf {
    it.endsWith(path, ignoreCase = true)
}?.dropLast(path.length)?.takeIf { it.isNotEmpty() }?.withoutLogin() ?: baseUrl

/** 去掉地址里的用户名和密码：`https://nas.example.com@evil.example` 连的是 evil.example，给用户看时会认错。 */
private fun String.withoutLogin(): String {
    val url = toHttpUrlOrNull() ?: return this
    if (url.username.isEmpty() && url.password.isEmpty()) return this
    return url.newBuilder().username("").password("").build().toString().trimEnd('/')
}

/**
 * 反向代理说服务器没开时，https 的 [address] 算没有回应：证书证明了是自己的反向代理。
 * http 的不算：回应的可能是别的网络里碰巧用同一个地址的设备，当作没有回应的话还会接着用它，把令牌发过去。
 */
private fun ServerError.isNoAnswer(address: String): Boolean = when (this) {
    ServerError.SERVER_DOWN -> address.startsWith("https:", ignoreCase = true)
    ServerError.SECURE_CONNECTION_FAILED -> true
    else -> isUnreachable
}
