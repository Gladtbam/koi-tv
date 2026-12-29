package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlinx.serialization.Serializable

/**
 * 首页上哪些要标“新”：上次打开 Koi 之后才入库、还没开始看的，过 [SHOWN] 不再标。
 *
 * 不记看过哪些条目，只记每次打开时媒体库里最新的是什么时候入库的，见 [LibraryVisit]。
 */
@Singleton
class NewItems internal constructor(
    private val service: MediaLibraryService,
    private val visits: LibraryVisitRepository,
    private val nowMillis: () -> Long,
) {
    @Inject
    constructor(
        service: MediaLibraryService,
        visits: LibraryVisitRepository,
    ) : this(service, visits, System::currentTimeMillis)

    /** 新入库的电影和单集的 ID，单集所在的剧和季也算在里面。没读到时为 null。 */
    suspend fun get(session: Session): Set<String>? {
        val added = (service.recentlyAdded(session, LIMIT) as? ServerResult.Success)?.value ?: return null
        val now = nowMillis()
        // 有的文件时间写错了，在很久以后。照它记的话，之后入库的都不算新的。电视的时钟没走对时，所有条目都这样，这次就不标
        val dated = added.filter { it.addedAt.toEpochMilli() <= now + CLOCK_TOLERANCE.inWholeMilliseconds }
        val newest = dated.maxOfOrNull { it.addedAt.toEpochMilli() } ?: return emptySet()
        var clockBehind = false
        val seen = visits.update(session.key) { stored ->
            // 有的盒子断电后从出厂时的日期走起，联网后才对准：以前每次打开、最近入库的都在将来。照这时的记会把以前的都清掉
            clockBehind = dated.size < added.size && stored.isNotEmpty() && stored.all { it.atMillis > now }
            if (clockBehind) stored else stored.visited(now, newest)
        }.firstOrNull()?.newestMillis
        if (clockBehind || seen == null) return emptySet()
        return dated.filter { it.addedAt.toEpochMilli() > seen && it.item.resumePositionMillis == null }
            .flatMapTo(mutableSetOf()) { listOfNotNull(it.item.id, it.item.seriesId, it.item.seasonId) }
    }

    internal companion object {
        /** 第一次在首页上看到以后，标这么久。 */
        val SHOWN = 3.days

        /** 隔这么久才再记一次：一天里打开几次和一次没有分别。 */
        val VISIT_GAP = 12.hours

        /** 服务器和电视的时钟差这么多以内都算正常。 */
        val CLOCK_TOLERANCE = 1.days

        /** 一次入库更多时，只标最近的这些。 */
        const val LIMIT = 200
    }
}

/** 打开了一次 Koi：电视上是 [atMillis]，当时媒体库里最新的是 [newestMillis] 入库的。 */
@Serializable
data class LibraryVisit(val atMillis: Long, val newestMillis: Long)

/**
 * 记下 [now] 又打开了一次，这时最新的是 [newest] 入库的。
 *
 * 结果不会是空的，第一项是 [NewItems.SHOWN] 以前最后一次打开（没有那么早的就是第一次打开），
 * 比它的 [LibraryVisit.newestMillis] 更晚入库的，都是这几天里才第一次看到。
 */
internal fun List<LibraryVisit>.visited(now: Long, newest: Long): List<LibraryVisit> {
    // 时钟往回调过时，记在将来的不能用
    val past = filter { it.atMillis <= now }
    val kept = past.drop(past.indexOfLast { it.atMillis <= now - NewItems.SHOWN.inWholeMilliseconds }.coerceAtLeast(0))
    val last = kept.lastOrNull() ?: return listOf(LibraryVisit(now, newest))
    if (now - last.atMillis < NewItems.VISIT_GAP.inWholeMilliseconds) return kept
    // 最新的那一集看过以后就不在里面了，不能因此倒退
    return kept + LibraryVisit(now, maxOf(newest, last.newestMillis))
}

/** 每个账号最近几次打开 Koi，存在电视上。账号用 [Session.key] 区分。 */
interface LibraryVisitRepository {

    /** 返回改过以后的。 */
    suspend fun update(accountKey: String, transform: (List<LibraryVisit>) -> List<LibraryVisit>): List<LibraryVisit>

    /** 退出账号时清掉。 */
    suspend fun clear(accountKey: String)
}

@Serializable
internal data class StoredLibraryVisits(val accounts: Map<String, List<LibraryVisit>> = emptyMap())

internal object StoredLibraryVisitsSerializer :
    Serializer<StoredLibraryVisits> by StoredJsonSerializer(
        StoredLibraryVisits.serializer(),
        StoredLibraryVisits(),
        "最近几次打开",
    )

/** 用 DataStore 存成应用私有目录里的 JSON 文件。 */
internal class DataStoreLibraryVisitRepository(private val dataStore: DataStore<StoredLibraryVisits>) :
    LibraryVisitRepository {

    override suspend fun update(
        accountKey: String,
        transform: (List<LibraryVisit>) -> List<LibraryVisit>,
    ): List<LibraryVisit> = dataStore.updateData {
        StoredLibraryVisits(it.accounts + (accountKey to transform(it.accounts[accountKey].orEmpty())))
    }
        .accounts.getValue(accountKey)

    override suspend fun clear(accountKey: String) {
        dataStore.updateData { StoredLibraryVisits(it.accounts - accountKey) }
    }
}
