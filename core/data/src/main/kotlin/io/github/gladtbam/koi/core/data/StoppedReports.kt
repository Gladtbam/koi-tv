package io.github.gladtbam.koi.core.data

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** 退出播放时报告看到了哪里。正好连不上服务器时先存在电视上，连上后自动补报。 */
interface StoppedReports {

    /** 应用启动时调用。Koi 开着时，有没报成的就隔一会儿试一次。 */
    fun start(scope: CoroutineScope)

    /** 报告播放结束，服务器同时会停掉这次播放的转码。 */
    suspend fun report(session: Session, report: PlaybackReport)

    /** 退出账号 [accountKey] 时删掉它没报成的。 */
    suspend fun clear(accountKey: String)
}

/**
 * 每次都先存、报告成功再删：断网时一次请求要等很久才失败，这期间 Koi 可能已经被关掉。
 * 补报前先看服务器上这一条最后是什么时候播放的，比存下来的晚（在别的设备上接着看了）就不报，免得盖掉新的进度。
 * 电视时钟不准时可能判断错，最多是少补一次或者盖掉别处几分钟内的进度。
 *
 * 播放中的进度报告失败不用管，下一次会带上新的位置。
 */
internal class DefaultStoppedReports(
    private val store: DataStore<StoredStops>,
    private val sessions: SessionRepository,
    private val readySession: ReadySession,
    private val addresses: ServerAddresses,
    private val playbackService: PlaybackService,
    private val playbackEvents: PlaybackEvents,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = { Log.i(TAG, it) },
) : StoppedReports {
    /** 正在报告的，不用补。 */
    private val reporting = MutableStateFlow(emptySet<StoredStop>())

    override fun start(scope: CoroutineScope) {
        scope.launch {
            combine(readySession.whileVisible, store.data, reporting) { session, stored, busy ->
                session != null && stored.stops.any { it !in busy }
            }.distinctUntilChanged().collectLatest { waiting ->
                var pause = FIRST_RETRY_MS
                while (waiting) {
                    catchUp()
                    delay(pause)
                    pause = (pause * 2).coerceAtMost(MAX_RETRY_MS)
                }
            }
        }
    }

    override suspend fun report(session: Session, report: PlaybackReport) {
        val stop = StoredStop(
            accountKey = session.key,
            itemId = report.itemId,
            mediaSourceId = report.mediaSourceId,
            playSessionId = report.playSessionId,
            positionMillis = report.positionMillis,
            stoppedAtMillis = nowMillis(),
        )
        reporting.update { it + stop }
        try {
            change { it.with(stop) }
            send(session, stop, report)
        } finally {
            reporting.update { it - stop }
        }
    }

    override suspend fun clear(accountKey: String) =
        change { stored -> StoredStops(stored.stops.filterNot { it.accountKey == accountKey }) }

    private suspend fun catchUp() {
        val waiting = store.data.first().stops - reporting.value
        for ((key, stops) in waiting.groupBy { it.accountKey }) {
            if (sessions.sessions.first().none { it.key == key }) {
                clear(key)
                continue
            }
            // 有几个地址时先选一个。电视换了网络时，地址上可能是别的设备，确认过才把令牌发过去
            addresses.prepare(key)
            val session = sessions.sessions.first().firstOrNull { it.key == key } ?: continue
            if (!addresses.confirm(session.server)) continue
            for (stop in stops) catchUp(session, stop)
        }
    }

    private suspend fun catchUp(session: Session, stop: StoredStop) {
        when (val last = playbackService.lastPlayed(session, stop.itemId)) {
            is ServerResult.Failure -> if (last.error in HOPELESS) remove(stop)
            is ServerResult.Success -> if ((last.value?.toEpochMilli() ?: 0) > stop.stoppedAtMillis) {
                log("服务器上有更新的观看进度，不补报")
                remove(stop)
            } else {
                log("补报断网时没报成的观看进度")
                send(session, stop, stop.toReport())
            }
        }
    }

    private suspend fun send(session: Session, stop: StoredStop, report: PlaybackReport) {
        val result = playbackService.reportStopped(session, report)
        // 先通知再删：删掉最后一条后，补报的循环就停了，后面的代码不一定会执行
        playbackEvents.onUserDataChanged(stop.itemId)
        if (result is ServerResult.Success || (result as ServerResult.Failure).error in HOPELESS) remove(stop)
    }

    private suspend fun remove(stop: StoredStop) = change { StoredStops(it.stops - stop) }

    /** 存储空间满了之类写不进去时，照常报告，只是这次没有兜底。 */
    private suspend fun change(transform: (StoredStops) -> StoredStops) {
        try {
            store.updateData { transform(it) }
        } catch (e: IOException) {
            log("存不下没报成的观看进度：${e.message}")
        }
    }

    internal companion object {
        private const val TAG = "StoppedReports"
        const val FIRST_RETRY_MS = 15_000L
        const val MAX_RETRY_MS = 5 * 60_000L

        /** 再试也没用的错误：条目已经从服务器上删了，或者账号看不到它了。 */
        private val HOPELESS = setOf(ServerError.ITEM_NOT_FOUND, ServerError.NOT_ALLOWED)
    }
}

/** 一次播放结束时的位置。[stoppedAtMillis] 是退出播放的时刻，按电视的时钟。 */
@Serializable
internal data class StoredStop(
    /** [Session.key]。 */
    val accountKey: String,
    val itemId: String,
    val mediaSourceId: String,
    val playSessionId: String,
    val positionMillis: Long,
    val stoppedAtMillis: Long,
) {
    fun toReport() = PlaybackReport(
        itemId = itemId,
        mediaSourceId = mediaSourceId,
        playSessionId = playSessionId,
        positionMillis = positionMillis,
        isPaused = true,
        audioStreamIndex = null,
        subtitleStreamIndex = null,
    )
}

@Serializable
internal data class StoredStops(val stops: List<StoredStop> = emptyList()) {

    /** 同一部片只留最近一次的。 */
    fun with(stop: StoredStop) = StoredStops(
        (stops.filterNot { it.accountKey == stop.accountKey && it.itemId == stop.itemId } + stop).takeLast(LIMIT),
    )

    companion object {
        const val LIMIT = 50
    }
}

internal object StoredStopsSerializer :
    Serializer<StoredStops> by StoredJsonSerializer(StoredStops.serializer(), StoredStops(), "没报成的观看进度")
