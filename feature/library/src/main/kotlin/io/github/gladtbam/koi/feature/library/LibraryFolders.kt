package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort

/** 媒体库平时按 [library] 列；选了按文件夹看时，列文件夹里的这一层。 */
internal fun LibraryView.kindOf(library: BrowseKind): BrowseKind = if (folders) BrowseKind.FOLDER else library

/**
 * 这一页列的是不是服务器的文件夹：选了按文件夹看，或者从那里一层层点进来的（[inFolders]）。
 * 文件夹排在影片前面；平时打开的合集、家庭视频库里不分先后。
 */
internal fun LibraryView.foldersFirst(inFolders: Boolean): Boolean = folders || inFolders

/**
 * 换成按文件夹看。文件夹里能用的筛选只有看没看过和收藏，其他的去掉，不然什么都列不出来、筛选面板里也没有它；
 * 不能按片长排。
 */
internal fun LibraryView.inFolders(): LibraryView {
    val sortable = sort != BrowseSort.RUNTIME
    return copy(
        folders = true,
        filter = BrowseFilter(played = filter.played, favoritesOnly = filter.favoritesOnly),
        sort = if (sortable) sort else BrowseSort.NAME,
        reversed = reversed && sortable,
    )
}

/** 能不能把同一合集的电影合成一张：只有电影库整理好的列表能，按文件夹看时不能。 */
internal fun LibraryView.canGroup(library: BrowseKind): Boolean = library == BrowseKind.MOVIES && !folders
