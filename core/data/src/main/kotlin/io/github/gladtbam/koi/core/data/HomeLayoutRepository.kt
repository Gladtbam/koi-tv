package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.model.MediaLibrary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

/**
 * 每个账号自己的首页和左侧导航：首页各行的顺序、哪些行不显示，导航里不显示哪些媒体库。
 *
 * 账号用 [io.github.gladtbam.koi.core.model.Session.key] 区分；没改过的账号是默认布局。
 */
interface HomeLayoutRepository {

    fun layout(accountKey: String): Flow<HomeLayout>

    suspend fun update(accountKey: String, transform: (HomeLayout) -> HomeLayout)
}

/**
 * 首页的行用 [HomeRowKeys] 里的键表示。
 *
 * 媒体库是服务器上的，会增减：布局里只记改过的部分，没提到的行和媒体库按默认处理。
 */
@Serializable
data class HomeLayout(
    /** 调整过的行顺序；没列出的行（比如后来新加的媒体库）按默认顺序排在后面。 */
    val rowOrder: List<String> = emptyList(),
    val hiddenRows: Set<String> = emptySet(),
    /** 左侧导航里不显示的媒体库 id。 */
    val hiddenLibraries: Set<String> = emptySet(),
) {

    /** 把默认顺序的 [defaultKeys] 按这个布局排好，不显示的行也在里面。 */
    fun order(defaultKeys: List<String>): List<String> {
        val present = defaultKeys.toSet()
        val head = rowOrder.filter { it in present }.distinct()
        val placed = head.toSet()
        return head + defaultKeys.filter { it !in placed }
    }

    fun isRowShown(key: String): Boolean = key !in hiddenRows

    fun withRowShown(key: String, shown: Boolean): HomeLayout =
        copy(hiddenRows = if (shown) hiddenRows - key else hiddenRows + key)

    /**
     * 把 [key] 这一行移到 [target]（在 [order] 排好的顺序里的位置，超出范围的按两头算），
     * 记下移动后的完整顺序。
     */
    fun withRowMoved(key: String, defaultKeys: List<String>, target: Int): HomeLayout {
        val current = order(defaultKeys).toMutableList()
        if (!current.remove(key)) return this
        current.add(target.coerceIn(0, current.size), key)
        return copy(rowOrder = current)
    }

    fun isLibraryShown(id: String): Boolean = id !in hiddenLibraries

    fun withLibraryShown(id: String, shown: Boolean): HomeLayout =
        copy(hiddenLibraries = if (shown) hiddenLibraries - id else hiddenLibraries + id)
}

/** 首页各行的键，首页和设置共用。 */
object HomeRowKeys {
    const val CONTINUE_WATCHING = "resume"
    const val NEXT_UP = "next-up"
    const val FAVORITES = "favorites"
    private const val LATEST_PREFIX = "latest-"

    /** [libraryId] 这个库最近添加的内容。 */
    fun latest(libraryId: String): String = LATEST_PREFIX + libraryId

    /** 默认顺序：继续观看、接下来、收藏，然后按服务器的顺序列出每个视频库最近添加的内容。 */
    fun defaults(libraries: List<MediaLibrary>): List<String> =
        listOf(CONTINUE_WATCHING, NEXT_UP, FAVORITES) + libraries.filter { it.type.isVideo }.map { latest(it.id) }
}

@Serializable
internal data class StoredHomeLayouts(
    /** 键是 [io.github.gladtbam.koi.core.model.Session.key]。 */
    val accounts: Map<String, HomeLayout> = emptyMap(),
)

internal object StoredHomeLayoutsSerializer :
    Serializer<StoredHomeLayouts> by StoredJsonSerializer(StoredHomeLayouts.serializer(), StoredHomeLayouts(), "首页布局")

/** 用 DataStore 存成应用私有目录里的 JSON 文件。改回默认布局的账号不留记录。 */
internal class DataStoreHomeLayoutRepository(
    private val dataStore: DataStore<StoredHomeLayouts>,
) : HomeLayoutRepository {

    override fun layout(accountKey: String): Flow<HomeLayout> =
        dataStore.data.map { it.accounts[accountKey] ?: HomeLayout() }.distinctUntilChanged()

    override suspend fun update(accountKey: String, transform: (HomeLayout) -> HomeLayout) {
        dataStore.updateData { stored ->
            val updated = transform(stored.accounts[accountKey] ?: HomeLayout())
            val accounts = if (updated == HomeLayout()) stored.accounts - accountKey else stored.accounts + (accountKey to updated)
            stored.copy(accounts = accounts)
        }
    }
}
