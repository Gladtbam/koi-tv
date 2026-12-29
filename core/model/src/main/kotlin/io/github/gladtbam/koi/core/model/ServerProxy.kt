package io.github.gladtbam.koi.core.model

import java.net.Authenticator
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.URI
import java.net.URISyntaxException
import kotlinx.serialization.Serializable

/** 名字写进文件，不能改。 */
enum class ProxyType { HTTP, SOCKS5 }

/** 连接一台服务器用的代理。[user] 为空时不用登录。 */
@Serializable
data class ServerProxy(
    val type: ProxyType,
    val host: String,
    val port: Int,
    val user: String = "",
    val password: String = "",
) {
    /** 显示用的“主机:端口”。 */
    val address: String get() = if (':' in host) "[$host]:$port" else "$host:$port"

    /** 主机名不在这里解析：系统和 OkHttp 连接时自己会。 */
    fun toJavaProxy(): Proxy = Proxy(
        if (type == ProxyType.HTTP) Proxy.Type.HTTP else Proxy.Type.SOCKS,
        InetSocketAddress.createUnresolved(host, port),
    )

    /** 不带地址和密码：可能进日志和错误报告。 */
    override fun toString(): String = "ServerProxy($type)"

    companion object {
        /**
         * 用户填的内容；没有写端口、写得不对时返回 null。[address] 可以是整条粘贴的 `socks5://用户名:密码@主机:端口`，
         * 里面写明的类型优先于 [type]，另外填的用户名、密码优先于里面的。
         */
        fun parse(type: ProxyType, address: String, user: String, password: String): ServerProxy? {
            val text = address.trim()
            val scheme = text.substringBefore("://", missingDelimiterValue = "").lowercase()
            val actualType = when (scheme) {
                "" -> type
                "http", "https" -> ProxyType.HTTP
                "socks", "socks5", "socks5h" -> ProxyType.SOCKS5
                else -> return null
            }
            val uri = try {
                URI("proxy://" + text.substringAfter("://").trimEnd('/'))
            } catch (_: URISyntaxException) {
                return null
            }
            val host = uri.host?.removeSurrounding("[", "]")
            if (host.isNullOrEmpty() || uri.port !in 1..MAX_PORT || !uri.path.isNullOrEmpty()) return null
            val login = uri.userInfo.orEmpty()
            val typedUser = user.trim()
            return ServerProxy(
                type = actualType,
                host = host,
                port = uri.port,
                user = typedUser.ifEmpty { login.substringBefore(':') },
                password = if (typedUser.isEmpty() && password.isEmpty()) login.substringAfter(':', "") else password,
            )
        }

        private const val MAX_PORT = 65535
    }
}

/**
 * 代理要求登录时给出用户名和密码。SOCKS5 的登录、HttpURLConnection 经过 HTTP 代理的登录，系统都只来问这一个全局的，
 * 应用启动时装上。服务器自己要求登录（401）时不回答。
 */
class ProxyLogins(private val routes: () -> ServerRoutes) : Authenticator() {

    override fun getPasswordAuthentication(): PasswordAuthentication? {
        // SOCKS5 问的时候没有写明是代理在问
        val type = when {
            requestingProtocol.equals("SOCKS5", ignoreCase = true) -> ProxyType.SOCKS5
            requestorType == RequestorType.PROXY -> ProxyType.HTTP
            else -> return null
        }
        val proxy =
            routes().proxies.firstOrNull {
                it.type == type && it.host.equals(requestingHost, ignoreCase = true) && it.port == requestingPort
            }
        return proxy?.takeIf { it.user.isNotEmpty() }?.let {
            PasswordAuthentication(it.user, it.password.toCharArray())
        }
    }
}
