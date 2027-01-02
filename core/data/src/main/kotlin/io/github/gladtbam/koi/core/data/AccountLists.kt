package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

/**
 * 每个账号各有一份的列表，只存在这台电视上：正在重看的剧（[Rewatch]）、不再追的剧（[DroppedSeries]）和最近几次打开
 * （[LibraryVisit]）。账号用 [io.github.gladtbam.koi.core.model.Session.key] 区分，互相看不到。
 */
interface AccountLists<T> {

    fun of(accountKey: String): Flow<List<T>>

    /** 返回改过以后的。 */
    suspend fun update(accountKey: String, transform: (List<T>) -> List<T>): List<T>

    /** 退出账号时清掉。 */
    suspend fun clear(accountKey: String)
}

@Serializable
internal data class StoredAccountLists<T>(val accounts: Map<String, List<T>> = emptyMap())

/** 用 DataStore 存成应用私有目录里的 JSON 文件。每个账号最多留最后 [limit] 项。 */
internal class DataStoreAccountLists<T>(
    private val dataStore: DataStore<StoredAccountLists<T>>,
    private val limit: Int,
) : AccountLists<T> {

    override fun of(accountKey: String): Flow<List<T>> =
        dataStore.data.map { it.accounts[accountKey].orEmpty() }.distinctUntilChanged()

    override suspend fun update(accountKey: String, transform: (List<T>) -> List<T>): List<T> =
        dataStore.updateData { stored ->
            val changed = transform(stored.accounts[accountKey].orEmpty()).takeLast(limit)
            StoredAccountLists(
                if (changed.isEmpty()) stored.accounts - accountKey else stored.accounts + (accountKey to changed),
            )
        }.accounts[accountKey].orEmpty()

    override suspend fun clear(accountKey: String) {
        update(accountKey) { emptyList() }
    }
}
