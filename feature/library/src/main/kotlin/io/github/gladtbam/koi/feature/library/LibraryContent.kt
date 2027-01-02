package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError

data class LibraryUiState(
    val view: LibraryView = LibraryView(),
    /** 能按哪些类型、年份等筛选。还没读到、读取失败或者这类媒体库没有这些条件时为 null。 */
    val filterOptions: FilterOptions? = null,
    /** 上一次没读到 [filterOptions]。 */
    val filterOptionsFailed: Boolean = false,
    /** 字母或年份的跳转栏。只在按名称、按年份排序，内容够多时有。 */
    val jumpIndex: JumpIndex? = null,
    /** 字母跳转后要把焦点放上去的条目，焦点放好后清掉。 */
    val jumpFocus: JumpFocus? = null,
    val content: LibraryContent = LibraryContent.Loading,
) {
    val sort: BrowseSort get() = view.sort
    val filter: BrowseFilter get() = view.filter

    /** 同一合集的电影现在是不是合成一张。没选过时服务器按自己的设置列：列出来的有合集（[MediaType.FOLDER]）就是合了。 */
    val grouped: Boolean
        get() = view.groupCollections
            ?: (content as? LibraryContent.Items)?.items.orEmpty().any { it.type == MediaType.FOLDER }
}

/** 字母跳转后要获得焦点的条目。[serial] 每次跳转都不同，连着跳到同一项也会再放一次焦点。 */
data class JumpFocus(val itemId: String, val serial: Int)

sealed interface LibraryContent {
    data object Loading : LibraryContent

    /** 媒体库里没有 Koi 能打开的内容，或者没有符合筛选条件的内容。 */
    data object Empty : LibraryContent

    data class Error(val error: ServerError) : LibraryContent

    /**
     * 服务器列表里从第 [startIndex] 项到第 [nextIndex] 项之前的内容。一般从头开始；
     * 跳到后面的字母时从那一段开始读，往回滚时再读前面的。
     */
    data class Items(
        val items: List<MediaItem>,
        /** 服务器上一共有多少项。 */
        val totalCount: Int,
        /** 已经显示的内容从服务器列表的第几项开始。 */
        val startIndex: Int = 0,
        /**
         * 已经从服务器读到第几项，下一页从这里开始。
         * 读到的条目里 Koi 打不开的（音乐、图片等）不显示，所以可能比 [startIndex] 加上 [items] 的数量多。
         */
        val nextIndex: Int,
        val loadingMore: Boolean = false,
        /** 读下一页失败了；要用户点重试才再读，免得一直失败一直请求。 */
        val loadMoreFailed: Boolean = false,
        val loadingEarlier: Boolean = false,
        /** 读前面一页失败了，同样要用户点重试。 */
        val loadEarlierFailed: Boolean = false,
    ) : LibraryContent {
        val hasMore: Boolean get() = nextIndex < totalCount
        val hasEarlier: Boolean get() = startIndex > 0
    }
}

/** 还没有可以显示的：正在读，或者读到的全是打不开的（文件夹里开头都是照片），还在接着读后面的。 */
internal val LibraryContent.isWaiting: Boolean
    get() = this == LibraryContent.Loading ||
        (this is LibraryContent.Items && items.isEmpty() && !loadMoreFailed && !loadEarlierFailed)

/** 从服务器列表的第 [start] 项读到的一段。 */
internal fun ItemPage.toContent(start: Int): LibraryContent {
    val received = start + items.size
    return LibraryContent.Items(
        items = items.filter { it.canOpen }.distinctBy { it.id },
        // 一项都没读到时以读到的为准：服务器给的总数不对，也不会一直请求下一页
        totalCount = if (items.isEmpty()) received else totalCount,
        startIndex = start,
        nextIndex = received,
    ).orEmpty()
}

/** 前后都读完了还是没有能打开的内容，就当作空的媒体库。 */
internal fun LibraryContent.Items.orEmpty(): LibraryContent =
    if (items.isEmpty() && !hasMore && !hasEarlier) LibraryContent.Empty else this

/** 把从第 [start] 项读到的下一页接在后面。 */
internal fun LibraryContent.Items.append(page: ItemPage, start: Int): LibraryContent.Items {
    val received = start + page.items.size
    return copy(
        // 前面的内容在读的过程中可能有增减，同一项出现两次会让列表崩溃，去重一次
        items = (items + page.items.filter { it.canOpen }).distinctBy { it.id },
        // 这一页是空的就到此为止，免得服务器给的总数不对时一直请求
        totalCount = if (page.items.isEmpty()) received else page.totalCount,
        nextIndex = received,
        loadingMore = false,
        loadMoreFailed = false,
    )
}

/** 把从第 [start] 项读到的前一页接在前面。 */
internal fun LibraryContent.Items.prepend(page: ItemPage, start: Int): LibraryContent.Items {
    // 已经显示的条目不动，焦点和滚动位置才不会跳；前一页里和它们重复的去掉
    val shown = items.mapTo(HashSet()) { it.id }
    val earlier = page.items.filter { it.canOpen && it.id !in shown }.distinctBy { it.id }
    return copy(
        items = earlier + items,
        startIndex = start,
        loadingEarlier = false,
        loadEarlierFailed = false,
    )
}

/** Koi 能打开的条目：视频和剧集进详情页，合集和文件夹进下一层媒体库页。 */
private val MediaItem.canOpen: Boolean get() = type != MediaType.OTHER
