package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.ServerError
import java.util.Locale

/** 服务器的时间单位是 100 纳秒（.NET 的 tick），一毫秒是 10000 个。 */
const val TICKS_PER_MILLISECOND = 10_000L

/** 服务器的 HTTP 状态码换成失败原因。401、404 的含义看在做什么，由调用方给出。 */
fun httpStatusError(status: Int, unauthorized: ServerError, notFound: ServerError): ServerError = when (status) {
    HTTP_UNAUTHORIZED -> unauthorized
    HTTP_NOT_FOUND -> notFound
    else -> ServerError.UNKNOWN
}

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
