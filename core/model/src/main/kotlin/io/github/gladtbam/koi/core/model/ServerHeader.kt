package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/**
 * 用户给服务器填的一个自定义请求头。服务器放在反向代理后面、代理要求每个请求都带上某个请求头时用，
 * 比如 Cloudflare Access 的服务令牌。[value] 等同于密码，不能进日志、错误报告和导出的设置。
 */
@Serializable
data class ServerHeader(val name: String, val value: String) {
    override fun toString(): String = "$name: ***"
}

/** 填的请求头不能用的原因。 */
enum class HeaderProblem {
    /** 名称或值没有填。 */
    INCOMPLETE,

    /** 名称里有不允许的字符，或者太长。 */
    INVALID_NAME,

    /** 由 Koi 或网络库自己设，填了会和它们冲突。 */
    RESERVED_NAME,

    /** Jellyfin 自己的登录令牌就放在 Authorization 里，只有 Emby 能另外填。 */
    AUTHORIZATION_ON_JELLYFIN,

    /** 值里有换行、中文等不允许的字符，或者太长。 */
    INVALID_VALUE,

    /** 一台服务器填了太多个。 */
    TOO_MANY,
}

/** 自定义请求头的规则。 */
object HeaderRules {

    /** 一台服务器最多填几个。 */
    const val MAX_HEADERS = 10
    private const val MAX_NAME_LENGTH = 128

    /** 常见的代理对所有请求头合计只收 8 KB。 */
    private const val MAX_VALUE_LENGTH = 4096

    private const val AUTHORIZATION = "authorization"

    /** RFC 9110 里请求头名称允许的字符。 */
    private val NAME = Regex("[A-Za-z0-9!#$%&'*+.^_`|~-]+")

    /** 只对相邻两跳起作用的、由网络库按请求内容算出来的，以及 Koi 自己设的。 */
    private val RESERVED = setOf(
        "connection", "keep-alive", "te", "trailer", "transfer-encoding", "upgrade", "expect", "http2-settings",
        "max-forwards",
        "host", "content-length", "content-type", "content-encoding", "content-range", "date",
        "accept", "accept-encoding", "accept-charset", "cache-control", "pragma", "user-agent", "origin",
        "range", "if-range", "if-match", "if-none-match", "if-modified-since", "if-unmodified-since",
    )

    /** 几组请求头整组不能填：代理的、WebSocket 的，和两家服务器放令牌用的。 */
    private val RESERVED_PREFIXES = listOf("proxy-", "sec-", "x-emby-", "x-mediabrowser-")

    /**
     * [type] 是服务器的类型，添加服务器时还不知道，为 null；[existing] 是已经填好的几个的名称，同名的会被换掉。
     * 能用时返回 null。
     */
    fun problem(header: ServerHeader, type: ServerType?, existing: List<String> = emptyList()): HeaderProblem? {
        val name = header.name.lowercase()
        return when {
            header.name.isEmpty() || header.value.isEmpty() -> HeaderProblem.INCOMPLETE
            header.name.length > MAX_NAME_LENGTH || !NAME.matches(header.name) -> HeaderProblem.INVALID_NAME
            name in RESERVED || RESERVED_PREFIXES.any(name::startsWith) -> HeaderProblem.RESERVED_NAME
            name == AUTHORIZATION && type == ServerType.JELLYFIN -> HeaderProblem.AUTHORIZATION_ON_JELLYFIN
            header.value.length > MAX_VALUE_LENGTH ||
                header.value.any { it !in ' '..'~' } -> HeaderProblem.INVALID_VALUE
            existing.count { !it.equals(header.name, ignoreCase = true) } >= MAX_HEADERS -> HeaderProblem.TOO_MANY
            else -> null
        }
    }

    /** 去掉两头的空白，和名称后面顺手复制来的冒号。 */
    fun clean(name: String, value: String): ServerHeader =
        ServerHeader(name.trim().removeSuffix(":").trimEnd(), value.trim())

    /** 一行一个，写成“名称: 值”，空行不算。有一行不对就整个不要，说明是第几行。 */
    fun parse(text: String): ParsedHeaders {
        var headers = emptyList<ServerHeader>()
        text.lines().forEachIndexed { index, line ->
            if (line.isBlank()) return@forEachIndexed
            val header = clean(line.substringBefore(':'), line.substringAfter(':', missingDelimiterValue = ""))
            val problem = problem(header, type = null, existing = headers.map { it.name })
            if (problem != null) return ParsedHeaders(emptyList(), problem, line = index + 1)
            headers = headers.with(header)
        }
        return ParsedHeaders(headers)
    }
}

/** [problem] 不为 null 时第 [line] 行不对。 */
class ParsedHeaders(val headers: List<ServerHeader>, val problem: HeaderProblem? = null, val line: Int = 0)

/** 加上 [header]，换掉原来同名的。请求头的名称不分大小写。 */
fun List<ServerHeader>.with(header: ServerHeader): List<ServerHeader> = without(header.name) + header

fun List<ServerHeader>.without(name: String): List<ServerHeader> = filterNot { it.name.equals(name, ignoreCase = true) }
