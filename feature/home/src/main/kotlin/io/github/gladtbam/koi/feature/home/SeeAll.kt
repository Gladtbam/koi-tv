package io.github.gladtbam.koi.feature.home

import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.HomeRowView
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.browseKind

/** “收藏”的“查看全部”打开的列表：不分媒体库。标题由页面按界面语言写，这里空着。 */
internal val AllFavorites =
    CustomHomeRow(parentId = "", name = "", kind = BrowseKind.FAVORITES, view = HomeRowView())

/**
 * “最近添加”的“查看全部”打开的列表：整个媒体库，最近添加的在前。家庭视频这类按文件夹放的打开后是文件夹，
 * 不是这一行里的视频，没有“查看全部”。
 */
internal fun allRecentlyAdded(library: MediaLibrary): CustomHomeRow? =
    library.type.browseKind?.takeIf { it == BrowseKind.MOVIES || it == BrowseKind.TV_SHOWS }?.let { kind ->
        CustomHomeRow(library.id, "", kind, view = HomeRowView(BrowseSort.DATE_ADDED), listName = library.name)
    }
