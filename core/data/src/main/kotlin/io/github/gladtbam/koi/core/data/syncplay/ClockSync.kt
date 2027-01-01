package io.github.gladtbam.koi.core.data.syncplay

import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SyncPlayService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/** 在一起看的组里时量服务器时钟（[clock]）：刚加入时连量几次，之后每分钟一次。 */
internal class ClockSync(
    private val service: SyncPlayService,
    private val clock: ServerClock,
    /** 每量到一次就调用。 */
    private val onMeasured: () -> Unit,
) {
    suspend fun run(session: Session, inGroup: Flow<Boolean>) = inGroup.distinctUntilChanged().collectLatest { joined ->
        if (!joined) return@collectLatest
        clock.reset()
        var measured = 0
        while (true) {
            measure(session)
            measured++
            delay(if (measured < GREEDY_SAMPLES) GREEDY_INTERVAL_MS else STEADY_INTERVAL_MS)
        }
    }

    /** 量完把延迟报给服务器。 */
    private suspend fun measure(session: Session) {
        val sent = clock.now()
        val result = service.serverClock(session)
        val received = clock.now()
        if (result !is ServerResult.Success) return
        clock.add(sent, result.value, received)
        service.ping(session, clock.pingMillis)
        onMeasured()
    }

    companion object {
        const val GREEDY_SAMPLES = 4
        const val GREEDY_INTERVAL_MS = 1_000L
        const val STEADY_INTERVAL_MS = 60_000L
    }
}
