package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

/** 正在重看的一部剧，以及最近放的是哪一集。 */
@Serializable
data class Rewatch(
    val seriesId: String,
    /** 分段的单集是第一段的 ID，也就是服务器列出的那个。 */
    val episodeId: String,
    /** 季号和集号，[episodeId] 在服务器上找不到时（换了文件）按它们找。 */
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    /** 这一集看完了，接下来是它后面的一集；没看完时接下来还是它。 */
    val finished: Boolean,
    /** 什么时候放的，按电视的时钟。 */
    val watchedAtMillis: Long,
)

/** 每个账号正在重看哪些剧，存在电视上；服务器上看过的标记不动。账号用 [io.github.gladtbam.koi.core.model.Session.key] 区分。 */
interface RewatchRepository {

    /** 最近看的在最后。 */
    fun rewatches(accountKey: String): Flow<List<Rewatch>>

    suspend fun update(accountKey: String, transform: (List<Rewatch>) -> List<Rewatch>)

    /** 退出账号时清掉。 */
    suspend fun clear(accountKey: String)
}

@Serializable
internal data class StoredRewatches(val accounts: Map<String, List<Rewatch>> = emptyMap()) {

    fun with(accountKey: String, rewatches: List<Rewatch>): StoredRewatches = StoredRewatches(
        if (rewatches.isEmpty()) accounts - accountKey else accounts + (accountKey to rewatches.takeLast(LIMIT)),
    )

    companion object {
        /** 每个账号最多记这么多部，再多时忘掉最久没看的。首页每次刷新都要问服务器这几部各看到哪了。 */
        const val LIMIT = 10
    }
}

internal object StoredRewatchesSerializer :
    Serializer<StoredRewatches> by StoredJsonSerializer(StoredRewatches.serializer(), StoredRewatches(), "正在重看的剧")

/** 用 DataStore 存成应用私有目录里的 JSON 文件。 */
internal class DataStoreRewatchRepository(private val dataStore: DataStore<StoredRewatches>) : RewatchRepository {

    override fun rewatches(accountKey: String): Flow<List<Rewatch>> =
        dataStore.data.map { it.accounts[accountKey].orEmpty() }.distinctUntilChanged()

    override suspend fun update(accountKey: String, transform: (List<Rewatch>) -> List<Rewatch>) {
        dataStore.updateData { it.with(accountKey, transform(it.accounts[accountKey].orEmpty())) }
    }

    override suspend fun clear(accountKey: String) = update(accountKey) { emptyList() }
}
