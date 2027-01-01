package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseSort
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/** 媒体库页怎么排：海报墙，一行一部、带简介的列表，或者横图。旧版本不认识 [LANDSCAPE]，当作海报墙。 */
enum class LibraryLayout { POSTERS, LIST, LANDSCAPE }

/**
 * 媒体库页上选的排序、筛选和布局。[reversed] 是按 [sort] 反过来排，[folders] 是按服务器的文件夹一层层看，
 * [groupCollections] 是同一合集的电影合成一张，没选过时为 null，见 [io.github.gladtbam.koi.core.model.BrowseQuery]。
 */
@Serializable
data class LibraryView(
    val sort: BrowseSort = BrowseSort.NAME,
    val filter: BrowseFilter = BrowseFilter(),
    val layout: LibraryLayout = LibraryLayout.POSTERS,
    val reversed: Boolean = false,
    val folders: Boolean = false,
    val groupCollections: Boolean? = null,
)

/**
 * 每个账号在每个媒体库（也包括合集和文件夹）里上次选的排序、筛选和布局，下次进去时照旧。
 *
 * 账号用 [io.github.gladtbam.koi.core.model.Session.key] 区分；没改过的是默认值。
 */
interface LibraryViewRepository {

    suspend fun view(accountKey: String, parentId: String): LibraryView

    suspend fun remember(accountKey: String, parentId: String, view: LibraryView)
}

@Serializable
internal data class StoredLibraryViews(
    /** 账号，然后是媒体库的 id；最近改的在最后。 */
    val accounts: Map<String, Map<String, LibraryView>> = emptyMap(),
) {
    /** 改回默认值的不留记录。 */
    fun with(accountKey: String, parentId: String, view: LibraryView): StoredLibraryViews {
        val others = accounts[accountKey].orEmpty() - parentId
        val views = if (view == LibraryView()) {
            others
        } else {
            (others + (parentId to view)).entries.toList().takeLast(LIMIT).associate { it.toPair() }
        }
        return StoredLibraryViews(if (views.isEmpty()) accounts - accountKey else accounts + (accountKey to views))
    }

    companion object {
        /** 合集和文件夹可能很多，每个账号只留最近改的这么多个。 */
        const val LIMIT = 100
    }
}

internal object StoredLibraryViewsSerializer :
    Serializer<StoredLibraryViews> by StoredJsonSerializer(
        StoredLibraryViews.serializer(),
        StoredLibraryViews(),
        "媒体库的排序和筛选",
    )

/** 用 DataStore 存成应用私有目录里的 JSON 文件。 */
internal class DataStoreLibraryViewRepository(private val dataStore: DataStore<StoredLibraryViews>) :
    LibraryViewRepository {

    override suspend fun view(accountKey: String, parentId: String): LibraryView =
        dataStore.data.first().accounts[accountKey]?.get(parentId) ?: LibraryView()

    override suspend fun remember(accountKey: String, parentId: String, view: LibraryView) {
        dataStore.updateData { it.with(accountKey, parentId, view) }
    }
}
