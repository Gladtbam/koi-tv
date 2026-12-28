package io.github.gladtbam.koi.feature.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.HomeRowKeys
import io.github.gladtbam.koi.core.data.HomeRowView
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
    view: Flow<LibraryView>,
) {
    /** 现在列的这些在不在首页上。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val onHome: StateFlow<Boolean> = combine(
        sessions.activeSession.flatMapLatest { session -> session?.let { homeLayouts.layout(it.key) } ?: flowOf(HomeLayout()) },
        view.map { HomeRowKeys.custom(parentId, facet, it.forHome) }.distinctUntilChanged(),
    ) { layout, key -> layout.hasCustomRow(key) }.stateIn(scope, SharingStarted.Eagerly, false)

    fun toggle(name: String, landscape: Boolean, view: LibraryView) {
        scope.launch {
            val session = sessions.activeSession.first() ?: return@launch
            val row = CustomHomeRow(parentId, name, kind, landscape, facet, view.forHome)
            homeLayouts.update(session.key) { if (it.hasCustomRow(row.key)) it.withoutCustomRow(row.key) else it.withCustomRow(row) }
        }
    }
}

/** 加到首页时带上的排序和筛选；都没选过时为 null。 */
internal val LibraryView.forHome: HomeRowView? get() = HomeRowView(sort, filter).takeIf { it != HomeRowView() }

/** 加到首页后的标题：这一页的名字，加上选了的筛选和排序，比如“动画 · 未看完 · 悬疑 · 排序：评分”。 */
@Composable
internal fun homeRowName(title: String, kind: BrowseKind, view: LibraryView, options: FilterOptions?): String = joinWithDot(
    listOf(title) + filterParts(kind, view.filter, options) +
        listOfNotNull(if (view.sort == BrowseSort.NAME) null else stringResource(R.string.library_sort_by, stringResource(view.sort.label(kind)))),
)
