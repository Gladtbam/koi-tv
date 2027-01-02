package io.github.gladtbam.koi.feature.home

import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.model.BrowseQuery
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session

/** 自己加的行 [row] 里的前 [limit] 项。不把合集合成一张，服务器设了也不合：老合集里新加的电影会排到后面去。 */
internal suspend fun MediaLibraryService.itemsOf(
    session: Session,
    row: CustomHomeRow,
    limit: Int,
): ServerResult<ItemPage> = browse(
    session,
    BrowseQuery(
        row.parentId,
        row.kind,
        row.sort,
        row.filter,
        row.reversed,
        foldersFirst = row.inFolders,
        groupCollections = false,
    ),
    0,
    limit,
)

/** [result] 为 null 表示这一行不显示，没有向服务器要；这次没读到时用 [fallback] 里原来的那一行。 */
internal fun MutableMap<String, HomeRow>.putItemsRow(
    key: String,
    title: RowTitle,
    style: CardStyle,
    result: ServerResult<List<MediaItem>>?,
    fallback: Map<String, HomeRow>,
    more: (List<MediaItem>) -> CustomHomeRow? = { null },
) {
    if (result.failedForNow) fallback[key]?.let { put(key, it) }
    // 同一行里条目重复会让列表崩溃，去重一次
    val items = (result as? ServerResult.Success)?.value?.distinctBy { it.id }.orEmpty()
    if (items.isNotEmpty()) put(key, HomeRow.Items(key, title, style, items, more(items)))
}

internal fun MutableMap<String, HomeRow>.putCustomRow(
    row: CustomHomeRow,
    result: ServerResult<ItemPage>,
    fallback: Map<String, HomeRow>,
) {
    if (result.failedForNow) fallback[row.key]?.let { put(row.key, it) }
    val page = (result as? ServerResult.Success)?.value ?: return
    // 文件夹里可能有 Koi 打不开的（音乐、图片）
    val items = page.items.filter { it.type != MediaType.OTHER }.distinctBy { it.id }
    if (items.isEmpty()) return
    val style = if (row.landscape) CardStyle.THUMB else CardStyle.POSTER
    put(
        row.key,
        HomeRow.Items(
            row.key,
            RowTitle.Custom(row.name),
            style,
            items,
            row.takeIf { page.totalCount > page.items.size },
        ),
    )
}

/** 海报行按 [layout] 用海报还是横图。这次没读到、留着原来内容的行也要照现在选的。 */
internal fun HomeRow.withPictures(layout: HomeLayout): HomeRow = when (this) {
    is HomeRow.Items -> when {
        style == CardStyle.THUMB -> this
        key in layout.landscapeRows -> copy(style = CardStyle.LANDSCAPE)
        else -> copy(style = CardStyle.POSTER)
    }
}

/** 只是这次没读到，不是以后都读不到了（比如合集删掉了）。 */
internal val ServerResult<*>?.failedForNow: Boolean
    get() = this is ServerResult.Failure && error.isTemporary

internal val ServerResult<*>.isExpired: Boolean
    get() = this is ServerResult.Failure && error == ServerError.SESSION_EXPIRED

internal val LibraryType.latestStyle: CardStyle
    get() = if (prefersLandscapeCards) CardStyle.THUMB else CardStyle.POSTER
