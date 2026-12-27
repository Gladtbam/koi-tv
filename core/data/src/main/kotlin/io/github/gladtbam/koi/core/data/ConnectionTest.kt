package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ServerInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/** 测到现在的结果，还没测到或者测不出来的是 null。 */
data class ConnectionResult(val latencyMillis: Long? = null, val bitsPerSecond: Long? = null)

/** 测当前账号到它的服务器的连接。 */
interface ConnectionTest {

    /** 正在用的服务器，地址是选中的那个。 */
    val server: Flow<ServerInfo?>

    /** 先测延迟，再测网速，每测完一项发出一次。服务器的地址没核对过时不去连，直接结束。 */
    fun run(): Flow<ConnectionResult>
}

internal class DefaultConnectionTest(
    sessions: SessionRepository,
    private val readySession: ReadySession,
    private val estimator: BandwidthEstimator,
) : ConnectionTest {

    override val server: Flow<ServerInfo?> = sessions.activeSession.map { it?.server }.distinctUntilChanged()

    override fun run(): Flow<ConnectionResult> = flow {
        val session = readySession.session.first() ?: return@flow
        val latency = estimator.latencyMillis(session) ?: return@flow
        emit(ConnectionResult(latencyMillis = latency))
        emit(ConnectionResult(latencyMillis = latency, bitsPerSecond = estimator.remeasure(session)?.total))
    }
}
