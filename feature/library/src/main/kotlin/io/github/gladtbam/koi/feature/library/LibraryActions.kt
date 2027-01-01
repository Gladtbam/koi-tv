package io.github.gladtbam.koi.feature.library

import androidx.compose.runtime.Stable
import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.MediaItem

/** 媒体库页上的操作，交给 [LibraryScreenContent]。 */
@Stable
internal class LibraryActions(
    val onItemClick: (MediaItem) -> Unit,
    val onItemMenu: (MediaItem) -> Unit,
    val onOpenUpcoming: () -> Unit,
    /** 只在这个媒体库里搜索；为 null 时没有这个按钮。 */
    val onSearch: (() -> Unit)?,
    val onOpenFacets: () -> Unit,
    val onToggleHomeRow: () -> Unit,
    val onSelectSort: (BrowseSort) -> Unit,
    /** 换布局，或者把合集合成一张。 */
    val onChangeView: ((LibraryView) -> LibraryView) -> Unit,
    val onSelectFolders: (Boolean) -> Unit,
    val onChangeFilter: ((BrowseFilter) -> BrowseFilter) -> Unit,
    val onLoadFilterOptions: () -> Unit,
    val onRetry: () -> Unit,
    val onLoadMore: () -> Unit,
    val onRetryLoadMore: () -> Unit,
    val onLoadEarlier: () -> Unit,
    val onRetryLoadEarlier: () -> Unit,
    val onJump: (JumpTarget) -> Unit,
    val onJumpFocused: () -> Unit,
    /** 网格一行排得下几张卡片。 */
    val onColumns: (Int) -> Unit,
) {
    companion object {
        /** 预览用，什么都不做。 */
        val NONE = LibraryActions(
            onItemClick = {},
            onItemMenu = {},
            onOpenUpcoming = {},
            onSearch = null,
            onOpenFacets = {},
            onToggleHomeRow = {},
            onSelectSort = {},
            onChangeView = {},
            onSelectFolders = {},
            onChangeFilter = {},
            onLoadFilterOptions = {},
            onRetry = {},
            onLoadMore = {},
            onRetryLoadMore = {},
            onLoadEarlier = {},
            onRetryLoadEarlier = {},
            onJump = {},
            onJumpFocused = {},
            onColumns = {},
        )
    }
}
