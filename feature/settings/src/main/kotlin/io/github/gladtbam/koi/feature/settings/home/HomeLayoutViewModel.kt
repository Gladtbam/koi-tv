package io.github.gladtbam.koi.feature.settings.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.HomeRowKeys
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.browseKind
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 首页的一行，按首页上的顺序列出，不显示的也在里面。 */
internal data class HomeRowItem(
    val key: String,
    val kind: HomeRowKind,
    /** [HomeRowKind.LATEST] 时是哪个媒体库。 */
    val libraryName: String? = null,
    val shown: Boolean = true,
)

internal enum class HomeRowKind { CONTINUE_WATCHING, NEXT_UP, FAVORITES, LATEST }

/** 左侧导航里的一个媒体库。 */
internal data class SidebarLibraryItem(val id: String, val name: String, val type: LibraryType, val shown: Boolean)

/** 在设置里对首页一行能做的事。 */
internal enum class HomeRowAction { TOGGLE, MOVE_UP, MOVE_DOWN, MOVE_TOP, MOVE_BOTTOM }

internal sealed interface HomeLayoutUiState {
    data object Loading : HomeLayoutUiState

    /** 读不到媒体库，列不出各库的行。 */
    data object Failed : HomeLayoutUiState

    data class Ready(
        val rows: List<HomeRowItem>,
        val libraries: List<SidebarLibraryItem>,
        /** 和默认布局不同。 */
        val customized: Boolean,
        val accountKey: String,
        /** 默认顺序的行，移动时要用。 */
        val defaultKeys: List<String>,
    ) : HomeLayoutUiState
}

/**
 * 设置里的“首页和侧栏”：当前账号的首页各行排什么顺序、显示哪些，侧栏里显示哪些媒体库。
 * 改了马上存下，首页和侧栏跟着变。
 */
@HiltViewModel
class HomeLayoutViewModel @Inject constructor(
    sessionRepository: SessionRepository,
    private val mediaLibraries: MediaLibraries,
    private val homeLayouts: HomeLayoutRepository,
) : ViewModel() {

    private val reloads = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    internal val uiState: StateFlow<HomeLayoutUiState> = combine(
        sessionRepository.activeSession.filterNotNull().distinctUntilChangedBy { it.key },
        reloads,
    ) { session, _ -> session }
        .flatMapLatest { session ->
            flow {
                emit(HomeLayoutUiState.Loading)
                when (val loaded = mediaLibraries.get(session)) {
                    is ServerResult.Failure -> emit(HomeLayoutUiState.Failed)
                    is ServerResult.Success -> emitAll(
                        homeLayouts.layout(session.key).map { layout -> ready(session.key, loaded.value, layout) },
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, HomeLayoutUiState.Loading)

    internal fun onRowAction(key: String, action: HomeRowAction) {
        val ready = uiState.value as? HomeLayoutUiState.Ready ?: return
        val index = ready.rows.indexOfFirst { it.key == key }
        if (index < 0) return
        update(ready.accountKey) { layout ->
            when (action) {
                HomeRowAction.TOGGLE -> layout.withRowShown(key, !layout.isRowShown(key))
                HomeRowAction.MOVE_UP -> layout.withRowMoved(key, ready.defaultKeys, index - 1)
                HomeRowAction.MOVE_DOWN -> layout.withRowMoved(key, ready.defaultKeys, index + 1)
                HomeRowAction.MOVE_TOP -> layout.withRowMoved(key, ready.defaultKeys, 0)
                HomeRowAction.MOVE_BOTTOM -> layout.withRowMoved(key, ready.defaultKeys, Int.MAX_VALUE)
            }
        }
    }

    internal fun setLibraryShown(id: String, shown: Boolean) {
        val ready = uiState.value as? HomeLayoutUiState.Ready ?: return
        update(ready.accountKey) { it.withLibraryShown(id, shown) }
    }

    /** 首页和侧栏都恢复默认。 */
    fun reset() {
        val ready = uiState.value as? HomeLayoutUiState.Ready ?: return
        update(ready.accountKey) { HomeLayout() }
    }

    fun retry() = reloads.update { it + 1 }

    private fun update(accountKey: String, transform: (HomeLayout) -> HomeLayout) {
        viewModelScope.launch { homeLayouts.update(accountKey, transform) }
    }

    private fun ready(accountKey: String, libraries: List<MediaLibrary>, layout: HomeLayout): HomeLayoutUiState.Ready {
        val defaultKeys = HomeRowKeys.defaults(libraries)
        val latest = libraries.associateBy { HomeRowKeys.latest(it.id) }
        val rows = layout.order(defaultKeys).map { key ->
            val shown = layout.isRowShown(key)
            when (key) {
                HomeRowKeys.CONTINUE_WATCHING -> HomeRowItem(key, HomeRowKind.CONTINUE_WATCHING, shown = shown)
                HomeRowKeys.NEXT_UP -> HomeRowItem(key, HomeRowKind.NEXT_UP, shown = shown)
                HomeRowKeys.FAVORITES -> HomeRowItem(key, HomeRowKind.FAVORITES, shown = shown)
                else -> HomeRowItem(key, HomeRowKind.LATEST, latest.getValue(key).name, shown)
            }
        }
        val sidebar = libraries.filter { it.type.browseKind != null }.map {
            SidebarLibraryItem(it.id, it.name, it.type, layout.isLibraryShown(it.id))
        }
        // 只看在列的行和媒体库：服务器上已经没有的东西留在布局里也没有影响
        val customized = rows.map { it.key } != defaultKeys || rows.any { !it.shown } || sidebar.any { !it.shown }
        return HomeLayoutUiState.Ready(rows, sidebar, customized, accountKey, defaultKeys)
    }
}
