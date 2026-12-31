package io.github.gladtbam.koi.core.data.network

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.FirstRunNotice
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.isLocalName
import io.github.gladtbam.koi.core.model.serverUrl
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.URISyntaxException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

enum class LocalNetworkState {
    /** 还没有哪里要用局域网。 */
    UNDECIDED,

    /** 正在问用户，等 [LocalNetworkAccess.answer]。 */
    ASKING,

    ALLOWED,

    /** 没有允许，互联网上的服务器照常能用。 */
    DENIED,
}

/**
 * Android 17 起，应用要用户允许才能连接局域网里的设备：连家里的服务器、自动发现、网络唤醒、给手机用的网页和投屏都要。
 * 更早的系统上一直是 [LocalNetworkState.ALLOWED]，什么也不问。
 *
 * 要用的地方先调 [settleFor] 或 [request]，提示由正在显示的页面按 [state] 画出来。
 * 没有允许时连接一般要等到超时才失败，所以要在连接之前问，不能等出错了再说。
 */
interface LocalNetworkAccess {
    val state: StateFlow<LocalNetworkState>

    /** 正停在 [settleFor] 里等用户回答，还不能连服务器。为别的事问时（[request]）服务器照常连着。 */
    val settling: StateFlow<Boolean>

    /**
     * 进入会话 [account] 连服务器之前调用。第一次总是问；以前问过而没有允许的，只在这台服务器的地址全在局域网里、
     * 不允许就用不了时再问，一次运行里最多问一次。这时页面还没显示，不等第一次打开时的说明页。
     */
    suspend fun settleFor(account: String)

    /**
     * 用户做了要用局域网的事，没有允许时再问一次，返回能不能用。[address] 不为 null 时只为连这个地址，
     * 它不在局域网里就不问。[again] 为 false 时，这次运行里已经选过“以后再说”就不再问。
     * 第一次打开时先等用户看完说明页。
     */
    suspend fun request(address: String? = null, again: Boolean = true): Boolean

    /** 用户选好了。 */
    fun answer(allowed: Boolean)

    /** 页面回到前台时重新看：可能刚在系统设置里允许了。 */
    fun refresh()

    /** 系统的询问窗口弹出过没有：弹出过几次都没允许时，系统不再弹出，只能去系统设置里改。 */
    var systemAsked: Boolean

    companion object {
        /** 系统权限的名称，Android 17 才有。写成文字，Lint 不会当成在旧系统上用新接口。 */
        const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
    }
}

/** 系统的权限，以及要一直记住的两件事。 */
internal interface LocalNetworkPlatform {
    /** 不需要这个权限的系统上总是 true。 */
    val granted: Boolean

    /** 用户回答过 Koi 的提示。 */
    var answered: Boolean

    var systemAsked: Boolean
}

@Singleton
internal class DefaultLocalNetworkAccess(
    private val platform: LocalNetworkPlatform,
    private val sessions: SessionRepository,
    /** 第一次打开时的说明页看过没有，看完再问。 */
    private val noticeRead: StateFlow<Boolean>,
    private val routes: ServerRoutes,
    private val isLocal: suspend (address: String) -> Boolean,
) : LocalNetworkAccess {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        sessions: SessionRepository,
        notice: FirstRunNotice,
        routes: ServerRoutes,
    ) :
        this(
            AndroidLocalNetworkPlatform(context),
            sessions,
            notice.acknowledged,
            routes,
            { isLocalAddress(it, resolve = routes::lookup) },
        )

    private val _state =
        MutableStateFlow(if (platform.granted) LocalNetworkState.ALLOWED else LocalNetworkState.UNDECIDED)
    override val state: StateFlow<LocalNetworkState> = _state.asStateFlow()

    private val _settling = MutableStateFlow(false)
    override val settling: StateFlow<Boolean> = _settling.asStateFlow()

    /** 这次运行里用户选过不允许。 */
    @Volatile
    private var declined = false

    override var systemAsked: Boolean by platform::systemAsked

    override suspend fun settleFor(account: String) {
        if (_state.value == LocalNetworkState.ALLOWED) return
        val server = sessions.session(account) ?: return
        val needed = !declined && (!platform.answered || server.allAddresses.all { needsLocalNetwork(it) })
        if (!needed) {
            _state.update { if (it == LocalNetworkState.UNDECIDED) LocalNetworkState.DENIED else it }
            return
        }
        _settling.value = true
        try {
            ask()
        } finally {
            _settling.value = false
        }
    }

    override suspend fun request(address: String?, again: Boolean): Boolean = when {
        _state.value == LocalNetworkState.ALLOWED -> true
        declined && !again -> false
        address != null && !needsLocalNetwork(address) -> false
        else -> {
            noticeRead.first { it }
            ask()
        }
    }

    /** 走代理时，要连的是代理，看它在不在局域网里。 */
    private suspend fun needsLocalNetwork(address: String): Boolean =
        isLocal(serverUrl(address)?.let(routes::proxyFor)?.address ?: address)

    private suspend fun ask(): Boolean {
        _state.update { if (it == LocalNetworkState.ALLOWED) it else LocalNetworkState.ASKING }
        return _state.first { it != LocalNetworkState.ASKING } == LocalNetworkState.ALLOWED
    }

    override fun answer(allowed: Boolean) {
        platform.answered = true
        if (!allowed) declined = true
        _state.value = if (allowed) LocalNetworkState.ALLOWED else LocalNetworkState.DENIED
    }

    override fun refresh() {
        if (platform.granted) _state.value = LocalNetworkState.ALLOWED
    }

    private suspend fun SessionRepository.session(account: String): ServerInfo? =
        sessions.first().firstOrNull { it.key == account }?.server
}

private class AndroidLocalNetworkPlatform(private val context: Context) : LocalNetworkPlatform {
    private val prefs = context.getSharedPreferences("koi_local_network", Context.MODE_PRIVATE)

    override val granted: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
            context.checkSelfPermission(LocalNetworkAccess.PERMISSION) == PackageManager.PERMISSION_GRANTED

    override var answered: Boolean
        get() = prefs.getBoolean("answered", false)
        set(value) = prefs.edit { putBoolean("answered", value) }

    override var systemAsked: Boolean
        get() = prefs.getBoolean("system_asked", false)
        set(value) = prefs.edit { putBoolean("system_asked", value) }
}

/**
 * [address]（可以省略协议和端口）是不是局域网里的。域名要查一次 DNS：家里的路由器可能把域名指到局域网地址。
 * 查不到的当作不是，要分开处理时用 [findLocalAddress]。
 */
internal suspend fun isLocalAddress(
    address: String,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    resolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
): Boolean = findLocalAddress(address, dispatcher, resolve) == true

/** 和 [isLocalAddress] 一样，DNS 没查到或者超时时为 null。 */
internal suspend fun findLocalAddress(
    address: String,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    resolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
): Boolean? {
    val host = hostOf(address) ?: return false
    // 只在局域网里有的名字，不用查；这类名字没有权限时也查不到
    if (isLocalName(host)) return true
    // 查 DNS 取消不了，超时后让它自己在后台结束，不等它
    val local = CoroutineScope(dispatcher).async {
        try {
            resolve(host).any { it.isLocalNetwork() }
        } catch (_: UnknownHostException) {
            null
        }
    }
    return withTimeoutOrNull(RESOLVE_TIMEOUT) { local.await() }
}

private fun hostOf(address: String): String? {
    val text = address.trim()
    return try {
        URI(if ("://" in text) text else "http://$text").host?.removeSurrounding("[", "]")
    } catch (_: URISyntaxException) {
        null
    }
}

/** 私有地址和链路本地地址。100.64.0.0/10 不算：它一般是 Tailscale 这类 VPN 的，不受这个权限限制。 */
private fun InetAddress.isLocalNetwork(): Boolean =
    isSiteLocalAddress || isLinkLocalAddress || (this is Inet6Address && (address[0].toInt() and 0xFE) == 0xFC)

private val RESOLVE_TIMEOUT = 3.seconds
