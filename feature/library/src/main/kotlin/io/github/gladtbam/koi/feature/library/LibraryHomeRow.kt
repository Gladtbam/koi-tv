package io.github.gladtbam.koi.feature.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.HomeRowKeys
import io.github.gladtbam.koi.core.data.HomeRowView
import io.github.gladtbam.koi.core.data.LibraryLayout
import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.ui.joinWithDot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * “加到首页”：把媒体库页现在列的内容变成首页的一行，或者从首页去掉。
 * 选了排序和筛选的连同它们一起加，和没选的、选得不同的是不同的行。
 */
internal class LibraryHomeRow(
    private val scope: CoroutineScope,
    private val sessions: SessionRepository,
    private val homeLayouts: HomeLayoutRepository,
    private val parentId: String,
    private val kind: BrowseKind,
    private val facet: TitleFacet?,
    private val inFolders: Boolean,
    view: Flow<LibraryView>,
) {
    /** 现在列的这些在不在首页上。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val onHome: StateFlow<Boolean> = combine(
        sessions.activeSession.flatMapLatest { session ->
            session?.let { homeLayouts.layout(it.key) } ?: flowOf(HomeLayout())
        },
        view.map { HomeRowKeys.custom(parentId, facet, it.forHome) }.distinctUntilChanged(),
    ) { layout, key -> layout.hasCustomRow(key) }.stateIn(scope, SharingStarted.Eagerly, false)

    /** [listName] 是没选筛选和排序时这一页的名字。 */
    fun toggle(name: String, listName: String, landscape: Boolean, view: LibraryView) {
        scope.launch {
            val session = sessions.activeSession.first() ?: return@launch
            val row =
                CustomHomeRow(
                    parentId,
                    name,
                    kind,
                    landscape,
                    facet,
                    view.forHome,
                    listName.takeIf { view.forHome != null },
                    inFolders,
                )
            homeLayouts.update(session.key) {
                if (it.hasCustomRow(row.key)) {
                    it.withoutCustomRow(row.key)
                } else {
                    // 这一页正用横图看着，加到首页也用横图；家庭视频这些本来就是横的，不用记
                    val pictures = view.layout == LibraryLayout.LANDSCAPE && !landscape
                    it.withCustomRow(row).withRowLandscape(row.key, pictures)
                }
            }
        }
    }
}

/** 加到首页时带上的排序和筛选；都没选过时为 null。 */
internal val LibraryView.forHome: HomeRowView? get() = HomeRowView(sort, filter, reversed).takeIf {
    it != HomeRowView()
}

/** “加到首页”这个按钮。[adding] 是按过了，还在等类型和制作公司的名字。 */
internal class HomeRowButton(val adding: Boolean, val press: () -> Unit)

/**
 * “加到首页”这个按钮做的事。[title] 是页面上写的，[listName] 是没选筛选和排序时的名字：从首页的一行打开后又改了筛选的，
 * 标题里写的还是原来的，要另外写。
 */
@Composable
internal fun rememberToggleHomeRow(
    uiState: LibraryUiState,
    kind: BrowseKind,
    title: String,
    listName: String,
    opened: HomeRowView?,
    onHome: Boolean,
    toggle: (name: String) -> Unit,
): HomeRowButton {
    val name = if (opened != null && uiState.view.forHome == opened) {
        title
    } else {
        homeRowName(
            listName,
            kind,
            uiState.view,
            uiState.filterOptions,
        )
    }
    val named = uiState.filterOptions != null || uiState.filterOptionsFailed ||
        uiState.filter.let { it.genreIds.isEmpty() && it.studioIds.isEmpty() }
    val currentToggle by rememberUpdatedState { toggle(name) }
    // 类型和制作公司的名字还没读到，标题写不出来：读到了再加
    var waiting by remember { mutableStateOf(false) }
    LaunchedEffect(waiting, named) {
        if (!waiting || !named) return@LaunchedEffect
        waiting = false
        currentToggle()
    }
    return HomeRowButton(adding = waiting) { if (named || onHome) currentToggle() else waiting = true }
}

/** 加到首页后的标题：这一页的名字，加上选了的筛选和排序，比如“动画 · 未看完 · 悬疑 · 排序：评分”。 */
@Composable
internal fun homeRowName(title: String, kind: BrowseKind, view: LibraryView, options: FilterOptions?): String =
    joinWithDot(
        listOf(title) + filterParts(kind, view.filter, options) +
            listOfNotNull(
                if (view.sort == BrowseSort.NAME && !view.reversed) {
                    null
                } else {
                    sortText(kind, view.sort, view.reversed)
                },
            ),
    )
