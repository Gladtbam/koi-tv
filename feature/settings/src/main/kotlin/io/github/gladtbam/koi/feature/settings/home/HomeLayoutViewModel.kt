package io.github.gladtbam.koi.feature.settings.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.HomeRowKeys
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.StartLibrary
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.feature.settings.cleanName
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
    /** [HomeRowKind.LATEST] 时是媒体库的名称，[HomeRowKind.CUSTOM] 时是这一行的标题。 */
    val name: String? = null,
    val shown: Boolean = true,
)

internal enum class HomeRowKind { CONTINUE_WATCHING, NEXT_UP, FAVORITES, SUGGESTIONS, LATEST, CUSTOM }

/** 左侧导航里的一个媒体库。 */
internal data class SidebarLibraryItem(val start: StartLibrary, val shown: Boolean) {
    val id: String get() = start.id
    val name: String get() = start.name
}

/** 在设置里对首页一行能做的事。[RENAME]、[REMOVE] 只有自己加的行才有。 */
internal enum class HomeRowAction { TOGGLE, MOVE_UP, MOVE_DOWN, MOVE_TOP, MOVE_BOTTOM, RENAME, REMOVE }

internal val HomeRowItem.actions: List<HomeRowAction>
    get() = if (kind == HomeRowKind.CUSTOM) {
        HomeRowAction.entries
    } else {
        HomeRowAction.entries - HomeRowAction.RENAME - HomeRowAction.REMOVE
    }

internal sealed interface HomeLayoutUiState {
    data object Loading : HomeLayoutUiState

    /** 读不到媒体库，列不出各库的行。 */
    data object Failed : HomeLayoutUiState

    data class Ready(
        val rows: List<HomeRowItem>,
        val libraries: List<SidebarLibraryItem>,
        val accountKey: String,
        /** 默认顺序的行，移动时要用。 */
        val defaultKeys: List<String>,
        /** “继续观看”和“接下来”合成了一行，[rows] 里没有“接下来”。 */
        val nextUpMerged: Boolean = false,
        /** 打开 Koi 时进入 [libraries] 里的哪个；为 null 时是首页。 */
        val startLibraryId: String? = null,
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
                HomeRowAction.REMOVE -> layout.withoutCustomRow(key)
                // 要先输入名字，见 [rename]
                HomeRowAction.RENAME -> layout
            }
        }
    }

    /** 清空了就当没改。 */
    internal fun rename(key: String, name: String) {
        val ready = uiState.value as? HomeLayoutUiState.Ready ?: return
        val cleaned = cleanName(name, MAX_ROW_NAME).ifEmpty { return }
        update(ready.accountKey) { it.withCustomRowNamed(key, cleaned) }
    }

    internal fun setNextUpMerged(merged: Boolean) {
        val ready = uiState.value as? HomeLayoutUiState.Ready ?: return
        update(ready.accountKey) { it.withNextUpMerged(merged) }
    }

    internal fun setLibraryShown(id: String, shown: Boolean) {
        val ready = uiState.value as? HomeLayoutUiState.Ready ?: return
        update(ready.accountKey) { it.withLibraryShown(id, shown) }
    }

    /** 打开 Koi 时进入 [id] 这个媒体库，为 null 时是首页。 */
    internal fun setStartLibrary(id: String?) {
        val ready = uiState.value as? HomeLayoutUiState.Ready ?: return
        val start = ready.libraries.firstOrNull { it.id == id }?.start
        update(ready.accountKey) { it.copy(startLibrary = start) }
    }

    /** 首页和侧栏都恢复默认，自己加的行留着。 */
    fun reset() {
        val ready = uiState.value as? HomeLayoutUiState.Ready ?: return
        update(ready.accountKey) { it.reset() }
    }

    fun retry() = reloads.update { it + 1 }

    private fun update(accountKey: String, transform: (HomeLayout) -> HomeLayout) {
        viewModelScope.launch { homeLayouts.update(accountKey, transform) }
    }

    private fun ready(accountKey: String, libraries: List<MediaLibrary>, layout: HomeLayout): HomeLayoutUiState.Ready {
        val defaultKeys = layout.defaultKeys(libraries)
        val latest = libraries.associate { HomeRowKeys.latest(it.id) to it.name }
        val custom = layout.customRows.associate { it.key to it.name }
        val rows = layout.order(defaultKeys).map { key ->
            val shown = layout.isRowShown(key)
            when (key) {
                HomeRowKeys.CONTINUE_WATCHING -> HomeRowItem(key, HomeRowKind.CONTINUE_WATCHING, shown = shown)
                HomeRowKeys.NEXT_UP -> HomeRowItem(key, HomeRowKind.NEXT_UP, shown = shown)
                HomeRowKeys.FAVORITES -> HomeRowItem(key, HomeRowKind.FAVORITES, shown = shown)
                HomeRowKeys.SUGGESTIONS -> HomeRowItem(key, HomeRowKind.SUGGESTIONS, shown = shown)
                in custom -> HomeRowItem(key, HomeRowKind.CUSTOM, custom.getValue(key), shown)
                else -> HomeRowItem(key, HomeRowKind.LATEST, latest.getValue(key), shown)
            }
        }
        val sidebar =
            libraries.mapNotNull(StartLibrary::of).map { SidebarLibraryItem(it, layout.isLibraryShown(it.id)) }
        // 服务器上已经没有的，打开时会回到首页
        val start = layout.startLibrary?.id?.takeIf { id -> sidebar.any { it.id == id } }
        return HomeLayoutUiState.Ready(rows, sidebar, accountKey, defaultKeys, layout.mergeNextUp, start)
    }

    private companion object {
        /** 首页上一行标题放得下的长度。 */
        const val MAX_ROW_NAME = 40
    }
}
