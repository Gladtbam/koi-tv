package io.github.gladtbam.koi.feature.library

/** 什么都不做的操作，测试只换掉自己要看的。 */
internal fun libraryActions(
    onRetry: () -> Unit = {},
    onJump: (JumpTarget) -> Unit = {},
    onJumpFocused: () -> Unit = {},
) = LibraryActions(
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
    onRetry = onRetry,
    onLoadMore = {},
    onRetryLoadMore = {},
    onLoadEarlier = {},
    onRetryLoadEarlier = {},
    onJump = onJump,
    onJumpFocused = onJumpFocused,
    onColumns = {},
)
