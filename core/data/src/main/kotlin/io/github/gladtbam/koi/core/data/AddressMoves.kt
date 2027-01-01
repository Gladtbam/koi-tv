package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerRoute
import io.github.gladtbam.koi.core.model.isExactBaseOf
import io.github.gladtbam.koi.core.model.movedTo
import io.github.gladtbam.koi.core.model.serverUrl
import java.net.URL
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * 断了的地址各换成了哪个，见 [ServerRouteTable.inUse]。
 *
 * 请求里只有地址，不知道是给哪台服务器的，只能按保存着的地址认，见 [ownerOf]。说不清是哪台的一律不换：
 * 认错了会把一台服务器的令牌、密码发到另一台上。
 */
internal class AddressMoves {

    /** 断了的 [from] 换成了 [to]。不比较 URL：它的 equals 会去解析域名。 */
    private class Move(val from: URL, val to: URL)

    /** 地址 [address] 是服务器 [serverId] 的。 */
    class Owner(val serverId: String, val address: URL)

    /** 键是服务器 ID。 */
    private val moves = MutableStateFlow(emptyMap<String, List<Move>>())

    /** 保存着的服务器，几台里 ID 一样的是同一台的几个账号。 */
    @Volatile
    private var saved = emptyList<ServerRouteTable.Known>()

    /** 正在登录的服务器的地址。它还没存下，可能和保存着的某一台碰巧用同一个地址。 */
    @Volatile
    var signingIn: URL? = null

    fun save(servers: List<ServerRouteTable.Known>) {
        saved = servers
        moves.update { all -> all.filterKeys { id -> servers.any { it.serverId == id } } }
    }

    /** 本来要连 [url]，现在实际该连哪里。 */
    fun of(url: URL): URL = ownerOf(url)?.let { owner ->
        moves.value[owner.serverId].orEmpty().filter { it.from.isExactBaseOf(url) }.maxByOrNull { it.from.path.length }
    }?.let { url.movedTo(it.from, it.to) } ?: url

    /**
     * [url] 是哪台服务器的。一个主机上按路径分给几台时，是路径最长的那台的；几台填了同一个地址
     * （两个家里的都是 192.168.1.10）、或者正在登录的也是它时说不清，返回 null。
     */
    fun ownerOf(url: URL): Owner? {
        if (signingIn?.isExactBaseOf(url) == true) return null
        // 刚删掉的地址还有页面在用，只在换过的里面有
        val earlier = moves.value.map { (id, all) -> id to ServerRoute(all.map { it.from }, emptyList()) }
        val owners = (saved.map { it.serverId to it.route } + earlier)
            .mapNotNull { (id, route) -> route.addressOf(url)?.let { Owner(id, it) } }
        val longest = owners.maxOfOrNull { it.address.path.trimEnd('/').length } ?: return null
        val closest = owners.filter { it.address.path.trimEnd('/').length == longest }
        return closest.first().takeIf { closest.all { other -> other.serverId == it.serverId } }
    }

    /** 重新选过地址了，[server] 现在用的是它的 baseUrl。[working] 里的也连得上，正在用它们的不换；其余的都换成现在用的。 */
    fun settle(server: ServerInfo, working: Set<String>) {
        val current = serverUrl(server.baseUrl) ?: return
        val usable = working + server.baseUrl
        moves.update { all ->
            val before = all[server.id].orEmpty().flatMap { listOf(it.from.toString(), it.to.toString()) }
            val lost = (before + server.addresses).filter { it !in usable }.distinct()
                .mapNotNull { address -> serverUrl(address)?.let { Move(it, current) } }
            if (lost.isEmpty()) all - server.id else all + (server.id to lost)
        }
    }

    /** 这台服务器的都不换了。 */
    fun forget(serverId: String) = moves.update { it - serverId }
}
