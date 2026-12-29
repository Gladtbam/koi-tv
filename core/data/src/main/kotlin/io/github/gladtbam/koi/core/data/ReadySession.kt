package io.github.gladtbam.koi.core.data

import android.os.SystemClock
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest

/**
 * 不等页面打开、自己就会连服务器的功能（手机遥控、一起看、读权限、同步字体、导航里的媒体库）用的当前会话。
 *
 * 选好谁在看（有 PIN 的输过了）、服务器的地址也核对过之后才有，否则为 null：
 * 没选账号时别人不能用手机在电视上打开这个账号的内容，也不会把令牌发给碰巧用同一个地址的别的设备。
 */
@Singleton
class ReadySession internal constructor(
    activeSession: Flow<Session?>,
    gateState: Flow<AccountGateState>,
    private val addresses: ServerAddresses,
    /** 进入账号前正在问用户能不能连接局域网：现在连只会失败，答完再开始。 */
    settlingLocalNetwork: Flow<Boolean> = flowOf(false),
    /** 用户给这台服务器填的代理。 */
    proxyOf: (serverId: String) -> Flow<ServerProxy?> = { flowOf(null) },
    private val elapsedMillis: () -> Long,
) {
    @Inject
    constructor(
        sessions: SessionRepository,
        gate: AccountGate,
        addresses: ServerAddresses,
        localNetwork: LocalNetworkAccess,
        proxies: ServerProxies,
    ) :
        this(
            sessions.activeSession,
            gate.state,
            addresses,
            localNetwork.settling,
            proxies::proxy,
            SystemClock::elapsedRealtime,
        )

    /** 选好的账号；还不能连服务器时为 null。 */
    private val enteredSession: Flow<Session?> =
        combine(activeSession, settlingLocalNetwork) { session, settling -> session.takeUnless { settling } }

    /** [enteredSession] 和它的服务器用的代理。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val routedSession: Flow<Pair<Session?, ServerProxy?>> = enteredSession.flatMapLatest { session ->
        if (session == null) flowOf(null to null) else proxyOf(session.server.id).map { session to it }
    }

    private class Visible(val session: Session?, val proxy: ServerProxy?, val visit: Int)

    /** [visit] 是第几次打开 Koi：启动算一次，离开 [AWAY_AFTER_MS] 以上再回来又算一次。 */
    private data class Foreground(val visible: Boolean, val visit: Int)

    private val foreground = MutableStateFlow(Foreground(visible = false, visit = 0))
    private var leftAt: Long? = null

    /** 有没有 Koi 的页面在显示。在主线程上调用。 */
    fun setForeground(visible: Boolean) {
        val away = leftAt?.let { elapsedMillis() - it }
        leftAt = if (visible) null else elapsedMillis()
        // 离开久了可能已经换了网络，要先让核对过的地址作废，下面才会看到前台变了
        addresses.setForeground(visible)
        val last = foreground.value
        val again = visible && (last.visit == 0 || (away != null && away >= AWAY_AFTER_MS))
        foreground.value = Foreground(visible, if (again) last.visit + 1 else last.visit)
    }

    /** 换账号、重新登录、换了服务器地址时变化。 */
    val session: Flow<Session?> =
        combine(enteredSession, gateState, addresses.checks) { session, state, _ -> ready(session, state) }
            .distinctUntilChangedBy { it?.connection }

    /**
     * 只在 Koi 显示着时有，离开 [AWAY_AFTER_MS] 后为 null（切换页面时会短暂没有页面显示，不算离开）。
     * 离开很久再回来时，即使会话没变也再发一次。换了代理也是：一直开着的连接还走着原来的路，要重新连。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val whileVisible: Flow<Session?> = combine(
        routedSession,
        gateState,
        addresses.checks,
        foreground
            .transformLatest {
                if (!it.visible) delay(AWAY_AFTER_MS)
                emit(it)
            }
            .distinctUntilChanged(),
    ) { (session, proxy), state, _, foreground ->
        Visible(ready(session, state).takeIf { foreground.visible }, proxy, foreground.visit)
    }
        .distinctUntilChangedBy { now -> now.session?.connection?.let { Triple(it, now.proxy, now.visit) } }
        .map { it.session }

    /** 地址直接问 [addresses] 现在的情况：几个来源的变化到得有先有后，不能用旧的核对结果。 */
    private fun ready(session: Session?, state: AccountGateState): Session? =
        session?.takeIf { state == AccountGateState.Entered(it.key) && addresses.isChecked(it.server) }

    /** 变了就要重新连接的几项；权限之类的变化不算。 */
    private val Session.connection get() = Triple(key, accessToken, server.baseUrl)

    companion object {
        /** 离开 Koi 这么久才当作离开。 */
        const val AWAY_AFTER_MS = 30_000L
    }
}
