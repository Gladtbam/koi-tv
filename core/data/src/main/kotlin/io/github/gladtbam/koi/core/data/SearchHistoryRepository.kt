package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

/**
 * 每个账号最近搜过的词，只存在这台电视上。
 *
 * 账号用 [io.github.gladtbam.koi.core.model.Session.key] 区分，互相看不到。
 */
interface SearchHistoryRepository {

    /** 最近搜的在最前面，最多 [LIMIT] 个。 */
    fun history(accountKey: String): Flow<List<String>>

    /** 记下 [query]；已经有的（不分大小写）移到最前面。 */
    suspend fun record(accountKey: String, query: String)

    suspend fun clear(accountKey: String)

    companion object {
        const val LIMIT = 10
    }
}

@Serializable
internal data class StoredSearchHistory(
    /** 键是 [io.github.gladtbam.koi.core.model.Session.key]。 */
    val accounts: Map<String, List<String>> = emptyMap(),
)

internal object StoredSearchHistorySerializer :
    Serializer<StoredSearchHistory> by StoredJsonSerializer(
        StoredSearchHistory.serializer(),
        StoredSearchHistory(),
        "搜索历史",
    )

/** 用 DataStore 存成应用私有目录里的 JSON 文件。 */
internal class DataStoreSearchHistoryRepository(private val dataStore: DataStore<StoredSearchHistory>) :
    SearchHistoryRepository {

    override fun history(accountKey: String): Flow<List<String>> =
        dataStore.data.map { it.accounts[accountKey].orEmpty() }.distinctUntilChanged()

    override suspend fun record(accountKey: String, query: String) {
        val text = query.trim()
        if (text.isEmpty()) return
        dataStore.updateData { stored ->
            val others = stored.accounts[accountKey].orEmpty().filterNot { it.equals(text, ignoreCase = true) }
            stored.copy(
                accounts = stored.accounts +
                    (accountKey to (listOf(text) + others).take(SearchHistoryRepository.LIMIT)),
            )
        }
    }

    override suspend fun clear(accountKey: String) {
        dataStore.updateData { it.copy(accounts = it.accounts - accountKey) }
    }
}
