package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.hasLocalHost
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

/** 测一个地址有多快的进展。 */
sealed interface AddressSpeed {
    data object Testing : AddressSpeed

    /** 连不上，或者那个地址上不是这台服务器。 */
    data object Unreachable : AddressSpeed

    data class Measured(val latencyMillis: Long, val bitsPerSecond: Long) : AddressSpeed
}

/** 一台服务器的几个地址各有多快。用户允许自动选时（见 [ServerInfo.fastestAddress]），[ServerAddresses] 按测的结果选。 */
interface AddressSpeeds {

    /** 应用启动时调用。自动选的服务器每天在后台重新测一次，播放时不测。 */
    fun start(scope: CoroutineScope)

    /** 测当前账号所在服务器的每个地址，一个一个来，免得互相抢带宽；键是地址，每有进展就发出一次。 */
    fun test(): Flow<Map<String, AddressSpeed>>

    /** 改要不要自动选最快的。打开后要测过才知道哪个快，由调用的地方接着 [test]。 */
    suspend fun setAutomatic(server: ServerInfo, enabled: Boolean)
}

/** 上次测的结果，[bitsPerSecond] 里连不上的地址是 0。[atMillis] 是系统时间：重启电视后也要知道过了多久。 */
@Serializable
internal data class MeasuredAddresses(val atMillis: Long, val bitsPerSecond: Map<String, Long>)

/**
 * 按先后尝试的地址。自动选时局域网地址排在前面，其他的按 [speeds] 从快到慢，没测过的最后；正在用的要慢出一截才换，
 * 免得两个差不多快的来回换。
 */
internal fun ServerInfo.addressesToTry(speeds: Map<String, Long>?): List<String> {
    if (!fastestAddress || speeds == null) return addresses
    val (local, remote) = addresses.partition(::hasLocalHost)
    return local + remote.sortedByDescending { address ->
        (speeds[address] ?: 0L) * if (address == baseUrl) KEEP_CURRENT else 1.0
    }
}

private const val KEEP_CURRENT = 1.25

internal class DefaultAddressSpeeds(
    private val sessions: SessionRepository,
    private val store: ServerAddressStore,
    private val addresses: ServerAddresses,
    private val authenticator: ServerAuthenticator,
    /** 可以自己连服务器、Koi 又显示着时的当前会话，见 [ReadySession.whileVisible]。它只在换了连接时变，里面的地址列表可能是旧的。 */
    private val readySession: Flow<Session?>,
    private val isPlaying: Flow<Boolean>,
    private val now: () -> Long,
    /** 测会话里正在用的地址，测不出来时返回 null。 */
    private val measure: suspend (Session) -> AddressSpeed.Measured?,
) : AddressSpeeds {

    /** 页面上在测时，后台的等它测完再看还用不用测。 */
    private val mutex = Mutex()

    override fun start(scope: CoroutineScope) {
        scope.launch {
            combine(readySession, sessions.activeSession, isPlaying) { ready, session, playing ->
                session?.takeIf { it.key == ready?.key && it.server.picksFastest && !playing }
            }
                // 换了用哪个地址不算：测完就会换
                .distinctUntilChangedBy { it?.run { Triple(key, accessToken, server.addresses) } }
                .collectLatest { session ->
                    if (session == null || !isOutdated(session.server)) return@collectLatest
                    // 刚打开时页面正在加载
                    delay(SETTLE)
                    mutex.withLock { if (isOutdated(session.server)) measureAll(session).collect() }
                }
        }
    }

    private val ServerInfo.picksFastest: Boolean get() = fastestAddress && addresses.size >= 2

    /** 没测过、测过很久了，或者之后又添加了地址。 */
    private suspend fun isOutdated(server: ServerInfo): Boolean {
        val measured = store.addressSpeeds(server.id) ?: return true
        return now() - measured.atMillis !in 0..OUTDATED_AFTER.inWholeMilliseconds ||
            !measured.bitsPerSecond.keys.containsAll(server.addresses)
    }

    override fun test(): Flow<Map<String, AddressSpeed>> = flow {
        val session = sessions.activeSession.first() ?: return@flow
        mutex.withLock { measureAll(session).collect { emit(it) } }
    }

    private fun measureAll(session: Session): Flow<Map<String, AddressSpeed>> = flow {
        var results = emptyMap<String, AddressSpeed>()
        for (address in session.server.allAddresses) {
            emit(results + (address to AddressSpeed.Testing))
            results = results + (address to measure(session, address))
            emit(results)
        }
        finish(session, results.mapValues { (_, speed) -> (speed as? AddressSpeed.Measured)?.bitsPerSecond ?: 0L })
    }

    private suspend fun measure(session: Session, address: String): AddressSpeed {
        // 测速要带令牌，先确认那里是这台服务器
        val found = withTimeoutOrNull(CHECK_TIMEOUT) {
            authenticator.checkAddress(session.server, address)
        } as? AddressCheck.Found
        return found?.let {
            measure(session.copy(server = session.server.copy(baseUrl = it.address)))
        } ?: AddressSpeed.Unreachable
    }

    /** 换地址会让后台的 [collectLatest] 重新开始，不能换到一半被取消。 */
    private suspend fun finish(session: Session, speeds: Map<String, Long>) = withContext(NonCancellable) {
        // 一个都连不上是电视断了网，不算测过
        if (speeds.values.all { it == 0L }) return@withContext
        store.saveAddressSpeeds(session.server.id, MeasuredAddresses(now(), speeds))
        // 测的时候可能刚打开或者关掉自动选
        if (sessions.activeSession.first()?.server?.takeIf { it.id == session.server.id }?.picksFastest == true) {
            addresses.prepare(session.key, recheck = true)
        }
    }

    override suspend fun setAutomatic(server: ServerInfo, enabled: Boolean) {
        store.setFastestAddress(server.id, enabled)
        // 关掉后回到列表里的顺序
        if (!enabled) {
            sessions.sessions.first().firstOrNull {
                it.server.id == server.id
            }?.let { addresses.prepare(it.key, recheck = true) }
        }
    }

    private companion object {
        val SETTLE = 10.seconds
        val OUTDATED_AFTER = 24.hours
        val CHECK_TIMEOUT = 4.seconds
    }
}
