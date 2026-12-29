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
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

/** 退出播放时报告看到了哪里。正好连不上服务器时先存在电视上，连上后自动补报。 */
interface StoppedReports {

    /** 应用启动时调用。Koi 开着时，有没报成的就隔一会儿试一次。 */
    fun start(scope: CoroutineScope)

    /**
     * 报告播放结束，服务器同时会停掉这次播放的转码。
     *
     * [movedAtMillis] 是播放位置最后一次变化的时刻，按电视的时钟；断网停住、暂停很久再退出时，比退出的时刻早得多。
     * [parentIds] 是单集所属的季和剧集。[unfinished] 是还没发完的进度报告，先等它有结果：
     * 旧的进度晚到的话，服务器会改回旧的位置。
     */
    suspend fun report(
        session: Session,
        report: PlaybackReport,
        movedAtMillis: Long,
        parentIds: Set<String> = emptySet(),
        unfinished: Job? = null,
    )

    /** 在 Koi 里标记了 [itemId]（影片、一集、一季或整部剧）看没看过，或者移出了“继续观看”：之前没报成的不再补报，免得盖掉。 */
    suspend fun forget(session: Session, itemId: String)

    /** 退出账号 [accountKey] 时删掉它没报成的。 */
    suspend fun clear(accountKey: String)
}

/**
 * 每次都先存、报告成功再删：断网时一次请求要等很久才失败，这期间 Koi 可能已经被关掉。
 * 补报前先看服务器上这一条最后是什么时候播放的，比存下来的晚（在别的设备上接着看了）就不报，免得盖掉新的进度。
 * 电视时钟不准时可能判断错，最多是少补一次或者盖掉别处几分钟内的进度。没有对过时的盒子时间停在很多年前，
 * 这样存下的没法比较，直接补报，见 [CLOCK_SET_SINCE_MS]。
 *
 * 登录失效的账号先留着，重新登录后再补报；[KEEP_MS] 以后就不要了。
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

    /** 服务器已经不认的令牌，不再拿去试。 */
    private val rejectedTokens = mutableSetOf<String>()

    override fun start(scope: CoroutineScope) {
        scope.launch {
            dropOld()
            combine(readySession.whileVisible, store.data, reporting, sessions.sessions) {
                    session,
                    stored,
                    busy,
                    accounts,
                ->
                session != null && (stored.stops - busy).any { stop -> accounts.any { it.key == stop.accountKey } }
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

    override suspend fun report(
        session: Session,
        report: PlaybackReport,
        movedAtMillis: Long,
        parentIds: Set<String>,
        unfinished: Job?,
    ) {
        val stop = StoredStop(
            accountKey = session.key,
            itemId = report.itemId,
            mediaSourceId = report.mediaSourceId,
            playSessionId = report.playSessionId,
            positionMillis = report.positionMillis,
            movedAtMillis = movedAtMillis,
            parentIds = parentIds,
        )
        reporting.update { it + stop }
        try {
            playbackEvents.whileChanging {
                change { it.with(stop) }
                unfinished?.let {
                    withTimeoutOrNull(UNFINISHED_WAIT_MS) { it.join() }
                    it.cancel()
                }
                val result = playbackService.reportStopped(session, report)
                // 没报成时也通知：播放中报告过进度，页面上的可能已经旧了
                playbackEvents.onUserDataChanged(stop.itemId)
                settle(session, stop, result)
            }
        } finally {
            reporting.update { it - stop }
        }
    }

    override suspend fun forget(session: Session, itemId: String) = drop {
        it.accountKey == session.key && (it.itemId == itemId || itemId in it.parentIds)
    }

    override suspend fun clear(accountKey: String) = drop { it.accountKey == accountKey }

    private suspend fun dropOld() {
        val oldest = nowMillis() - KEEP_MS
        drop { it.movedAtMillis in CLOCK_SET_SINCE_MS..<oldest }
    }

    private suspend fun catchUp() {
        dropOld()
        val waiting = store.data.first().stops - reporting.value
        for ((key, stops) in waiting.groupBy { it.accountKey }) {
            val token = sessions.sessions.first().firstOrNull { it.key == key }?.accessToken
            if (token == null || token in rejectedTokens) continue
            // 有几个地址时先选一个。电视换了网络时，地址上可能是别的设备，确认过才把令牌发过去
            addresses.prepare(key)
            val session = sessions.sessions.first().firstOrNull { it.key == key } ?: continue
            if (!addresses.confirm(session.server)) continue
            catchUp(session, stops)
        }
    }

    private suspend fun catchUp(session: Session, stops: List<StoredStop>) {
        for (stop in stops) {
            when (catchUp(session, stop)) {
                ServerError.SESSION_EXPIRED -> {
                    rejectedTokens += session.accessToken
                    return
                }
                // 又断网了，剩下的也不用试
                ServerError.UNREACHABLE -> return
                else -> Unit
            }
        }
    }

    /** 返回没成功的原因。 */
    private suspend fun catchUp(session: Session, stop: StoredStop): ServerError? {
        val result = when (val last = playbackService.lastPlayed(session, stop.itemId)) {
            is ServerResult.Failure -> last
            is ServerResult.Success -> if (last.value.isNewerThan(stop)) {
                log("服务器上有更新的观看进度，不补报")
                ServerResult.Success(Unit)
            } else {
                log("补报断网时没报成的观看进度")
                playbackService.reportStopped(session, stop.toReport()).also {
                    // 先通知再删：删掉最后一条后，补报的循环就停了，后面的代码不一定会执行
                    if (it is ServerResult.Success) playbackEvents.onUserDataChanged(stop.itemId)
                }
            }
        }
        return settle(session, stop, result)
    }

    private fun Instant?.isNewerThan(stop: StoredStop): Boolean = this != null &&
        stop.movedAtMillis >= CLOCK_SET_SINCE_MS && isAfter(Instant.ofEpochMilli(stop.movedAtMillis))

    /**
     * 报成了，或者再试也没用时删掉，返回没报成的原因。服务器正在重启时，前面的反向代理对什么请求都可能回“没有”，
     * 所以先确认是服务器自己说的，不是的话当作连不上。
     */
    private suspend fun settle(session: Session, stop: StoredStop, result: ServerResult<*>): ServerError? {
        val error = (result as? ServerResult.Failure)?.error
        if (error in HOPELESS && !addresses.answers(session.server)) return ServerError.UNREACHABLE
        if (error == null || error in HOPELESS) drop { it == stop }
        return error
    }

    private suspend fun drop(unwanted: (StoredStop) -> Boolean) {
        if (store.data.first().stops.none(unwanted)) return
        change { stored -> StoredStops(stored.stops.filterNot(unwanted)) }
    }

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

        /** 报告结束前最多等没发完的进度这么久，再久多半是断网了，这次结束也报不成，留着以后补。 */
        const val UNFINISHED_WAIT_MS = 5_000L

        const val FIRST_RETRY_MS = 15_000L
        const val MAX_RETRY_MS = 5 * 60_000L

        /** 一直没报成的最多留 30 天。 */
        const val KEEP_MS = 30 * 24 * 60 * 60_000L

        /** 2025 年 1 月 1 日。比它早的时刻说明电视的时钟没有对过时：那时还没有 Koi。 */
        const val CLOCK_SET_SINCE_MS = 1_735_689_600_000L

        /** 再试也没用的错误：条目已经从服务器上删了，或者账号看不到它了。 */
        private val HOPELESS = setOf(ServerError.ITEM_NOT_FOUND, ServerError.NOT_ALLOWED)
    }
}

/** 一次播放结束时的位置。[movedAtMillis] 是位置最后一次变化的时刻，按电视的时钟。 */
@Serializable
internal data class StoredStop(
    /** [Session.key]。 */
    val accountKey: String,
    val itemId: String,
    val mediaSourceId: String,
    val playSessionId: String,
    val positionMillis: Long,
    val movedAtMillis: Long,
    /** 单集所属的季和剧集。 */
    val parentIds: Set<String> = emptySet(),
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
