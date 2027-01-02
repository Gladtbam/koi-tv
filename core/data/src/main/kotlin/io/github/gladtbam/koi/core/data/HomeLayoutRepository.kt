package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.SavedOrder
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.model.browseKind
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

/**
 * 每个账号自己的首页和左侧导航：首页各行的顺序、哪些行不显示，导航里各项的顺序、哪些不显示，打开 Koi 时进入哪一页。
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
    /** 自己加到首页的行，按加入的先后。 */
    val customRows: List<CustomHomeRow> = emptyList(),
    /** “接下来”合到“继续观看”那一行里，不单独成行。 */
    val mergeNextUp: Boolean = false,
    /** 屏保不用哪些媒体库的图。记不用的，后来新加的媒体库默认就用上。 */
    val screensaverExcluded: Set<String> = emptySet(),
    /** 打开 Koi 时进入哪个媒体库；为 null 时是首页。 */
    val startLibrary: StartLibrary? = null,
    /** 侧栏里调整过的顺序，键见 [SidebarKeys]；没列出的（比如后来新加的媒体库）按默认顺序排在后面。 */
    val sidebarOrder: List<String> = emptyList(),
    /** 侧栏里不显示的，键见 [SidebarKeys]；媒体库记在 [hiddenLibraries] 里。 */
    val hiddenSidebar: Set<String> = emptySet(),
    /** 改用横图的海报行。本来就是横图的（继续观看、接下来、家庭视频）不记在这里。 */
    val landscapeRows: Set<String> = emptySet(),
    /** “接下来”里不列超过几个月没看的剧；0 是一直列着。 */
    val nextUpMonths: Int = 0,
) {
    /** 在这以后没看过的剧不列在“接下来”里，[now] 是现在；为 null 时不管多久没看都列。 */
    fun nextUpSince(now: Instant): Instant? =
        if (nextUpMonths > 0) now.minus(Duration.ofDays(DAYS_IN_MONTH * nextUpMonths)) else null

    /** 首页上有哪些行，按默认顺序。 */
    fun defaultKeys(libraries: List<MediaLibrary>): List<String> =
        HomeRowKeys.defaults(libraries, customRows).filterNot { mergeNextUp && it == HomeRowKeys.NEXT_UP }

    /** 把默认顺序的 [defaultKeys] 按这个布局排好，不显示的行也在里面。 */
    fun order(defaultKeys: List<String>): List<String> = SavedOrder.arrange(rowOrder, defaultKeys)

    fun isRowShown(key: String): Boolean = key !in hiddenRows

    fun withRowShown(key: String, shown: Boolean): HomeLayout =
        copy(hiddenRows = if (shown) hiddenRows - key else hiddenRows + key)

    fun withRowLandscape(key: String, landscape: Boolean): HomeLayout =
        copy(landscapeRows = if (landscape) landscapeRows + key else landscapeRows - key)

    /**
     * 把 [key] 这一行移到 [target]（在 [order] 排好的顺序里的位置，超出范围的按两头算），
     * 记下移动后的完整顺序。
     */
    fun withRowMoved(key: String, defaultKeys: List<String>, target: Int): HomeLayout {
        if (key !in defaultKeys) return this
        if (!mergeNextUp) return copy(rowOrder = SavedOrder.move(rowOrder, defaultKeys, key, target))
        // 合成一行时顺序里没有“接下来”，给它留好位置：以后分开时还跟在“继续观看”后面
        val moved = SavedOrder.move(rowOrder - HomeRowKeys.NEXT_UP, defaultKeys, key, target).toMutableList()
        moved.add(moved.indexOf(HomeRowKeys.CONTINUE_WATCHING) + 1, HomeRowKeys.NEXT_UP)
        return copy(rowOrder = moved)
    }

    /** 合成的一行就是“继续观看”那一行，原来没显示的话一起显示出来。 */
    fun withNextUpMerged(merged: Boolean): HomeLayout =
        copy(mergeNextUp = merged).let { if (merged) it.withRowShown(HomeRowKeys.CONTINUE_WATCHING, true) else it }

    /** 首页上有没有 [key] 这个自己加的行；加了又设成不显示的不算。 */
    fun hasCustomRow(key: String): Boolean = customRows.any { it.key == key } && isRowShown(key)

    /** 加上 [row]，排在最后；已经加过的只是重新显示。 */
    fun withCustomRow(row: CustomHomeRow): HomeLayout =
        (if (customRows.any { it.key == row.key }) this else copy(customRows = customRows + row)).withRowShown(
            row.key,
            true,
        )

    /** 给自己加的行 [key] 换个标题。 */
    fun withCustomRowNamed(key: String, name: String): HomeLayout =
        copy(customRows = customRows.map { if (it.key == key) it.copy(name = name) else it })

    /** 去掉自己加的行，它的顺序、显示和用横图的设置也不留。 */
    fun withoutCustomRow(key: String): HomeLayout = copy(
        customRows = customRows.filter { it.key != key },
        rowOrder = rowOrder - key,
        hiddenRows = hiddenRows - key,
        landscapeRows = landscapeRows - key,
    )

    /** 各行的顺序、显示和图片、侧栏、打开时进入哪一页都恢复默认，自己加的行和屏保的留着。 */
    fun reset(): HomeLayout = HomeLayout(customRows = customRows, screensaverExcluded = screensaverExcluded)

    /** 只留首页用的几样：侧栏、屏保、打开时进入哪一页变了，首页不用重新读。 */
    fun onlyHome(): HomeLayout = copy(
        hiddenLibraries = emptySet(),
        screensaverExcluded = emptySet(),
        startLibrary = null,
        sidebarOrder = emptyList(),
        hiddenSidebar = emptySet(),
    )

    /** 导入的文件可能被改过：去掉重复的行，自己加的行、月数也不能大得离谱。 */
    fun coerced(): HomeLayout = copy(
        customRows = customRows.distinctBy { it.key }.take(MAX_CUSTOM_ROWS),
        nextUpMonths = nextUpMonths.coerceIn(0, MAX_MONTHS),
    )

    fun isLibraryShown(id: String): Boolean = id !in hiddenLibraries

    fun withLibraryShown(id: String, shown: Boolean): HomeLayout =
        copy(hiddenLibraries = if (shown) hiddenLibraries - id else hiddenLibraries + id)
}

/**
 * 打开 Koi 时进入的媒体库。要在读到媒体库列表之前打开，所以打开它要用的都存着；标题用服务器上现在的名字。
 * 同步时整个算一项：以后加字段的话，要像自己加的行那样补上旧版本写的里面没有的。
 */
@Serializable
data class StartLibrary(val id: String, val name: String, val kind: BrowseKind, val landscape: Boolean = false) {

    companion object {
        /** Koi 浏览不了的媒体库（音乐、图书）返回 null。 */
        fun of(library: MediaLibrary): StartLibrary? = library.type.browseKind?.let {
            StartLibrary(library.id, library.name, it, library.type.prefersLandscapeCards)
        }
    }
}

/** 每一行打开首页时都要请求一次服务器。自己一行一行加的到不了这么多，不用另外限制。 */
private const val MAX_CUSTOM_ROWS = 500

private const val DAYS_IN_MONTH = 30L
private const val MAX_MONTHS = 120

/** 在媒体库页上选好的排序和筛选，加到首页的行照着它列。[reversed] 是按 [sort] 反过来排。 */
@Serializable
data class HomeRowView(
    val sort: BrowseSort = BrowseSort.NAME,
    val filter: BrowseFilter = BrowseFilter(),
    val reversed: Boolean = false,
)

/**
 * 自己加到首页的一行，列出一个媒体库页里的前几项：整个服务器上或者媒体库 [parentId] 里的一类（[facet]），
 * 或者媒体库、合集、文件夹 [parentId] 里的内容。选过排序和筛选的，按 [view] 列；没选过的为 null。
 * 各项的意思和媒体库页的一样，[name] 是标题，可以改。
 */
@Serializable
data class CustomHomeRow(
    val parentId: String,
    val name: String,
    val kind: BrowseKind,
    val landscape: Boolean = false,
    val facet: TitleFacet? = null,
    val view: HomeRowView? = null,
    /** 有 [view] 时，没选排序和筛选的那一页叫什么：打开以后改了筛选，要用它另外写标题。 */
    val listName: String? = null,
    /** 从按文件夹浏览的那一页加来的，文件夹排在影片前面。 */
    val inFolders: Boolean = false,
) {
    val key: String get() = HomeRowKeys.custom(parentId, facet, view)

    /**
     * v0.22 读得懂。读不懂的行存到服务器上、写进导出的文件时要分开放：旧版本忽略不认识的几项，会把它当成
     * 整个媒体库的一行，或者用另一个键，删不掉。
     */
    val isPlain: Boolean get() = view == null && (facet == null || parentId.isEmpty())

    /** 没选过时，同一类的作品会越来越多，最近添加的在前；合集和文件夹按名称，和打开它时一样。 */
    val sort: BrowseSort get() = view?.sort ?: if (facet != null) BrowseSort.DATE_ADDED else BrowseSort.NAME

    val reversed: Boolean get() = view?.reversed == true

    val filter: BrowseFilter get() = (view?.filter ?: BrowseFilter()).let { facet?.narrow(it) ?: it }
}

/** 首页各行的键，首页和设置共用。 */
object HomeRowKeys {
    const val CONTINUE_WATCHING = "resume"
    const val NEXT_UP = "next-up"
    const val FAVORITES = "favorites"
    const val SUGGESTIONS = "suggestions"
    private const val LATEST_PREFIX = "latest-"
    private const val CUSTOM_PREFIX = "custom-"

    /** [libraryId] 这个库最近添加的内容。 */
    fun latest(libraryId: String): String = LATEST_PREFIX + libraryId

    /** 自己加的行，见 [CustomHomeRow]。 */
    fun custom(parentId: String, facet: TitleFacet?, view: HomeRowView? = null): String {
        // 同一个媒体库用不同的筛选可以加好几行：由选了什么算出来，加过的认得出
        val chosen = if (view == null) {
            ""
        } else {
            "~" + StoredJson.encodeToString(HomeRowView.serializer(), view).hashCode().toUInt().toString(16)
        }
        if (facet == null) return CUSTOM_PREFIX + parentId + chosen
        // 整个服务器上的一类没有 [parentId]，和某个媒体库里的同一类是两行
        val library = if (parentId.isEmpty()) "" else "@$parentId"
        return "$CUSTOM_PREFIX${facet.kind.name.lowercase()}-${facet.id}$library$chosen"
    }

    /** 默认顺序：继续观看、接下来、收藏、推荐，然后按服务器的顺序列出每个视频库最近添加的内容，最后是自己加的行。 */
    fun defaults(libraries: List<MediaLibrary>, customRows: List<CustomHomeRow>): List<String> =
        listOf(CONTINUE_WATCHING, NEXT_UP, FAVORITES, SUGGESTIONS) +
            libraries.filter { it.type.isVideo }.map { latest(it.id) } +
            customRows.map { it.key }
}

@Serializable
internal data class StoredHomeLayouts(
    /** 键是 [io.github.gladtbam.koi.core.model.Session.key]。 */
    val accounts: Map<String, HomeLayout> = emptyMap(),
)

internal object StoredHomeLayoutsSerializer :
    Serializer<StoredHomeLayouts> by StoredJsonSerializer(StoredHomeLayouts.serializer(), StoredHomeLayouts(), "首页布局")

/** 用 DataStore 存成应用私有目录里的 JSON 文件。改回默认布局的账号不留记录。 */
internal class DataStoreHomeLayoutRepository(private val dataStore: DataStore<StoredHomeLayouts>) :
    HomeLayoutRepository {

    override fun layout(accountKey: String): Flow<HomeLayout> =
        dataStore.data.map { it.accounts[accountKey] ?: HomeLayout() }.distinctUntilChanged()

    override suspend fun update(accountKey: String, transform: (HomeLayout) -> HomeLayout) {
        dataStore.updateData { stored ->
            val updated = transform(stored.accounts[accountKey] ?: HomeLayout())
            val accounts = if (updated == HomeLayout()) {
                stored.accounts - accountKey
            } else {
                stored.accounts + (accountKey to updated)
            }
            stored.copy(accounts = accounts)
        }
    }
}
