package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.model.MediaItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

/** 不再追的一部剧，和移出“接下来”时列的是哪一集。 */
@Serializable
data class DroppedSeries(
    val seriesId: String,
    val episodeId: String,
    /** 季号和集号：服务器上换了文件，同一集的 ID 会变。 */
    val seasonNumber: Int?,
    val episodeNumber: Int?,
) {
    /** 服务器说接下来的还是那一集：移出以后没有再看过这部剧。 */
    fun isStillAt(episode: MediaItem): Boolean = episode.id == episodeId ||
        (episodeNumber != null && episode.seasonNumber == seasonNumber && episode.episodeNumber == episodeNumber)
}

/** 每个账号不再追哪些剧，存在电视上，见 [NextUp]。账号用 [io.github.gladtbam.koi.core.model.Session.key] 区分。 */
interface DroppedSeriesRepository {

    fun series(accountKey: String): Flow<List<DroppedSeries>>

    suspend fun update(accountKey: String, transform: (List<DroppedSeries>) -> List<DroppedSeries>)

    /** 退出账号时清掉。 */
    suspend fun clear(accountKey: String)
}

@Serializable
internal data class StoredDroppedSeries(val accounts: Map<String, List<DroppedSeries>> = emptyMap()) {

    fun with(accountKey: String, series: List<DroppedSeries>): StoredDroppedSeries = StoredDroppedSeries(
        if (series.isEmpty()) accounts - accountKey else accounts + (accountKey to series.takeLast(LIMIT)),
    )

    companion object {
        /** 每个账号最多记这么多部，再多时忘掉最早移出的。首页要多向服务器要这么多集，才够去掉以后还能排满。 */
        const val LIMIT = 100
    }
}

internal object StoredDroppedSeriesSerializer :
    Serializer<StoredDroppedSeries> by StoredJsonSerializer(
        StoredDroppedSeries.serializer(),
        StoredDroppedSeries(),
        "不再追的剧",
    )

/** 用 DataStore 存成应用私有目录里的 JSON 文件。 */
internal class DataStoreDroppedSeriesRepository(private val dataStore: DataStore<StoredDroppedSeries>) :
    DroppedSeriesRepository {

    override fun series(accountKey: String): Flow<List<DroppedSeries>> =
        dataStore.data.map { it.accounts[accountKey].orEmpty() }.distinctUntilChanged()

    override suspend fun update(accountKey: String, transform: (List<DroppedSeries>) -> List<DroppedSeries>) {
        dataStore.updateData { it.with(accountKey, transform(it.accounts[accountKey].orEmpty())) }
    }

    override suspend fun clear(accountKey: String) = update(accountKey) { emptyList() }
}
