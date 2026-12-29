package io.github.gladtbam.koi.server.emby

import android.util.Log
import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.QuickConnectState
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.server.common.ServerAt
import io.github.gladtbam.koi.server.common.broadcastAddresses
import io.github.gladtbam.koi.server.common.checkCandidates
import io.github.gladtbam.koi.server.common.isRefusedBeforeServer
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Emby 没有 Jellyfin 那样的快速连接；Emby Connect 要另有 emby.media 账号，Koi 不支持。 */
@Singleton
internal class EmbyAuthenticator @Inject constructor(private val http: EmbyHttp) : ServerAuthenticator {

    override fun discoverLocalServers(): Flow<DiscoveredServer> = flow {
        DatagramSocket().use { socket ->
            socket.broadcast = true
            socket.soTimeout = RECEIVE_TIMEOUT_MS
            val probe = DISCOVERY_MESSAGE.toByteArray()
            for (address in broadcastAddresses()) {
                try {
                    socket.send(DatagramPacket(probe, probe.size, address, DISCOVERY_PORT))
                } catch (e: IOException) {
                    Log.w(TAG, "向 $address 广播失败", e)
                }
            }
            val deadline = System.nanoTime() + DISCOVERY_DURATION.inWholeNanoseconds
            // 别的设备可以冒用服务器的 ID：同一个 ID 报了几个地址时都列出来，不能只留先到的
            val seen = mutableSetOf<DiscoveredServer>()
            val buffer = ByteArray(RECEIVE_BUFFER_SIZE)
            while (System.nanoTime() < deadline) {
                currentCoroutineContext().ensureActive()
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val reply = parseDiscoveryReply(String(packet.data, 0, packet.length, Charsets.UTF_8)) ?: continue
                if (seen.add(reply)) emit(reply)
            }
        }
    }.catch { e ->
        if (e !is IOException) throw e
        Log.w(TAG, "局域网查找 Emby 失败", e)
    }.flowOn(Dispatchers.IO)

    override suspend fun connect(address: String): ServerResult<ServerInfo> = withContext(Dispatchers.IO) {
        val candidates = embyCandidates(address)
        if (candidates.isEmpty()) return@withContext ServerResult.Failure(ServerError.INVALID_ADDRESS)
        // 各个候选地址同时试，按顺序取第一个能用的（https 在前、原地址在默认端口前）。
        // 排在前面的能用就不等后面的：没开的端口要等到超时才失败
        coroutineScope {
            val probes = candidates.map { base ->
                async {
                    withTimeoutOrNull(PROBE_TIMEOUT) { probe(base) } ?: ServerResult.Failure(ServerError.UNREACHABLE)
                }
            }
            val errors = mutableListOf<ServerError>()
            for (probe in probes) {
                when (val result = probe.await()) {
                    is ServerResult.Success -> {
                        probes.forEach { it.cancel() }
                        return@coroutineScope result
                    }
                    is ServerResult.Failure -> errors += result.error
                }
            }
            ServerResult.Failure(mostUseful(errors))
        }
    }

    override suspend fun checkAddress(server: ServerInfo, address: String): AddressCheck = withContext(Dispatchers.IO) {
        checkCandidates(server.id, embyCandidates(address)) { candidate ->
            when (val result = probe(candidate)) {
                is ServerResult.Success -> ServerResult.Success(
                    ServerAt(result.value.id, result.value.baseUrl.takeIf { sameHost(it, candidate) } ?: candidate),
                )
                is ServerResult.Failure -> result
            }
        }
    }

    private suspend fun probe(baseUrl: String): ServerResult<ServerInfo> =
        callEmby(TAG, notFound = ServerError.NOT_A_SERVER) {
            val (finalUrl, body) = try {
                http.getFollowing(baseUrl, EmbyHttp.PUBLIC_INFO)
            } catch (e: EmbyStatusException) {
                if (!isRefusedBeforeServer(e.status)) throw e
                return@callEmby ServerResult.Failure(ServerError.NOT_A_SERVER)
            }
            val info = try {
                EmbyJson.decodeFromString<PublicSystemInfoDto>(body)
            } catch (_: IllegalArgumentException) {
                // 地址上是网页或别的服务
                return@callEmby ServerResult.Failure(ServerError.NOT_A_SERVER)
            }
            // 从 http:// 转到 https:// 这类：以后直接用转过去的地址，不然密码和令牌每次都先用明文发一遍
            checkServerInfo(info, redirectedBase(baseUrl, finalUrl, EmbyHttp.PUBLIC_INFO))
        }

    override suspend fun authenticateByName(
        server: ServerInfo,
        username: String,
        password: String,
    ): ServerResult<Session> = callEmby(TAG, unauthorized = ServerError.INVALID_CREDENTIALS) {
        val body =
            EmbyJson.encodeToString(AuthenticateByNameDto.serializer(), AuthenticateByNameDto(username, password))
        val response = http.post(server.baseUrl, "/Users/AuthenticateByName", token = null, body = body)
        val result = EmbyJson.decodeFromString<AuthenticationResultDto>(response)
        val token = result.accessToken
        val userId = result.user?.id
        if (token.isNullOrEmpty() || userId.isNullOrEmpty()) return@callEmby ServerResult.Failure(ServerError.UNKNOWN)
        ServerResult.Success(Session(server, userId, result.user.name ?: username, token))
    }

    override suspend fun isQuickConnectEnabled(server: ServerInfo): Boolean = false

    override fun quickConnect(server: ServerInfo): Flow<QuickConnectState> =
        flowOf(QuickConnectState.Failed(ServerError.QUICK_CONNECT_DISABLED))

    override suspend fun approveQuickConnect(session: Session, code: String): ServerResult<Boolean> =
        ServerResult.Failure(ServerError.NOT_SUPPORTED)

    override suspend fun logout(session: Session) {
        withTimeoutOrNull(LOGOUT_TIMEOUT) {
            val result = callEmby(TAG) {
                http.post(session.server.baseUrl, "/Sessions/Logout", session.accessToken, body = null)
                ServerResult.Success(Unit)
            }
            // 服务器连不上也照样退出，本地会话照常删除
            if (result is ServerResult.Failure) Log.w(TAG, "通知服务器注销会话失败：${result.error}")
        }
    }

    private companion object {
        const val TAG = "EmbyAuthenticator"
        const val DISCOVERY_MESSAGE = "who is EmbyServer?"
        const val DISCOVERY_PORT = 7359
        const val RECEIVE_TIMEOUT_MS = 500
        const val RECEIVE_BUFFER_SIZE = 4096
        val DISCOVERY_DURATION = 3.seconds
        val PROBE_TIMEOUT = 10.seconds
        val LOGOUT_TIMEOUT = 5.seconds
    }
}

/** 最低支持的 Emby 版本。字体附件的接口 4.9 才有，4.8 上片子里的字体在服务器转码时用不上。 */
private val MIN_VERSION = listOf(4, 8)

/** 检查已经登录过的服务器时，只跟着换协议、端口和路径，不跟着换主机：令牌之后要发到这个地址，而检查时的回应谁都能伪造。 */
internal fun sameHost(a: String, b: String): Boolean {
    val host = a.toHttpUrlOrNull()?.host ?: return false
    return host == b.toHttpUrlOrNull()?.host
}

/** 请求 [baseUrl] 加 [path] 最后到了 [finalUrl]：没被转走时就是 [baseUrl]，转走了就去掉末尾的 [path]；转到别的页面上时不管。 */
internal fun redirectedBase(baseUrl: String, finalUrl: String, path: String): String =
    finalUrl.substringBefore('?').takeIf {
        it.endsWith(path, ignoreCase = true)
    }?.dropLast(path.length)?.takeIf { it.isNotEmpty() } ?: baseUrl

/** 检查公开信息是不是来自 Emby，而且版本够新。Jellyfin 的这个接口带 ProductName，Emby 没有。 */
internal fun checkServerInfo(info: PublicSystemInfoDto, baseUrl: String): ServerResult<ServerInfo> {
    val id = info.id?.takeIf { it.isNotBlank() }
    val version = info.version?.takeIf { it.isNotBlank() }
    val product = info.productName.orEmpty()
    if (id == null || version == null || (product.isNotEmpty() && !product.contains("Emby", ignoreCase = true))) {
        return ServerResult.Failure(ServerError.NOT_A_SERVER)
    }
    val parts = version.split('.').map { it.toIntOrNull() ?: 0 }
    val tooOld = MIN_VERSION.indices.firstOrNull { parts.getOrElse(it) { 0 } != MIN_VERSION[it] }
        ?.let { parts.getOrElse(it) { 0 } < MIN_VERSION[it] } ?: false
    if (tooOld) return ServerResult.Failure(ServerError.UNSUPPORTED_VERSION)
    return ServerResult.Success(
        ServerInfo(
            id = id,
            name = info.serverName?.takeIf { it.isNotBlank() } ?: baseUrl,
            version = version,
            type = ServerType.EMBY,
            baseUrl = baseUrl,
        ),
    )
}

/**
 * 用户输入的地址可能省略协议和端口。依次试 https 和 http，没写端口时再试 Emby 的默认端口（8920、8096）。
 * Emby 的接口都在 `/emby` 下，地址里没写就补上。
 */
internal fun embyCandidates(input: String): List<String> {
    val trimmed = input.trim().trimEnd('/')
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return emptyList()
    val hasScheme = trimmed.contains("://")
    val authority = trimmed.substringAfter("://").substringBefore('/')
    val hasPort = Regex(":\\d+$").containsMatchIn(authority)
    val schemes = if (hasScheme) listOf(trimmed.substringBefore("://").lowercase()) else listOf("https", "http")
    val rest = trimmed.substringAfter("://")
    return schemes.flatMap { scheme ->
        if (scheme != "http" && scheme != "https") return@flatMap emptyList()
        val withPorts = if (hasPort) {
            listOf("$scheme://$rest")
        } else {
            val path = rest.removePrefix(authority)
            val port = if (scheme == "https") HTTPS_PORT else HTTP_PORT
            listOf("$scheme://$rest", "$scheme://$authority:$port$path")
        }
        withPorts.mapNotNull { url ->
            val parsed = url.toHttpUrlOrNull() ?: return@mapNotNull null
            val base = parsed.toString().trimEnd('/')
            if (parsed.encodedPath.trimEnd('/').endsWith("/emby", ignoreCase = true)) base else "$base/emby"
        }
    }.distinct()
}

private const val HTTPS_PORT = 8920
private const val HTTP_PORT = 8096

/** 局域网发现的回复。缺少 ID 或地址的回复没用。 */
internal fun parseDiscoveryReply(text: String): DiscoveredServer? {
    val reply = try {
        EmbyJson.decodeFromString<DiscoveryReplyDto>(text)
    } catch (_: IllegalArgumentException) {
        return null
    }
    val id = reply.id?.takeIf { it.isNotBlank() } ?: return null
    val address = reply.address?.takeIf { it.isNotBlank() } ?: return null
    return DiscoveredServer(id = id, name = reply.name?.takeIf { it.isNotBlank() } ?: address, address = address)
}

/** 所有候选地址都不可用时，挑最能说明问题的原因：真的连上了的地址给出的原因比“连不上”有用。 */
private fun mostUseful(errors: List<ServerError>): ServerError = listOf(
    ServerError.UNSUPPORTED_VERSION,
    ServerError.NOT_A_SERVER,
    ServerError.SECURE_CONNECTION_FAILED,
    ServerError.UNREACHABLE,
).firstOrNull { it in errors } ?: ServerError.UNREACHABLE
