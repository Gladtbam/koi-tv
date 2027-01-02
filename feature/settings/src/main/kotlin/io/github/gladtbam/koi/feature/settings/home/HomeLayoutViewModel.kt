package io.github.gladtbam.koi.feature.settings.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.HomeRowKeys
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.SidebarKeys
import io.github.gladtbam.koi.core.data.StartLibrary
import io.github.gladtbam.koi.core.data.isSidebarShown
import io.github.gladtbam.koi.core.data.sidebarKeys
import io.github.gladtbam.koi.core.data.withSidebarMoved
import io.github.gladtbam.koi.core.data.withSidebarShown
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SyncPlayAccess
import io.github.gladtbam.koi.feature.settings.arrange.RowAction
import io.github.gladtbam.koi.feature.settings.arrange.target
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
    /** 海报行用的是不是横图；本来就是横图、不能换的为 null。 */
    val landscape: Boolean? = null,
)

internal enum class HomeRowKind { CONTINUE_WATCHING, NEXT_UP, FAVORITES, SUGGESTIONS, LATEST, CUSTOM }

/** 左侧导航里的一项，不显示的也在里面。[library] 是媒体库，别的几项为 null。 */
internal data class SidebarItem(val key: String, val shown: Boolean = true, val library: StartLibrary? = null)

internal val HomeRowItem.actions: List<RowAction>
    get() = RowAction.entries.filter {
        when (it) {
            RowAction.PICTURES -> landscape != null
            RowAction.RENAME, RowAction.REMOVE -> kind == HomeRowKind.CUSTOM
            else -> true
        }
    }

internal sealed interface HomeLayoutUiState {
    data object Loading : HomeLayoutUiState

    /** 读不到媒体库，列不出各库的行。 */
    data object Failed : HomeLayoutUiState

    data class Ready(
        val rows: List<HomeRowItem>,
        val sidebar: List<SidebarItem>,
        val accountKey: String,
        /** 默认顺序的行，移动时要用。 */
        val defaultKeys: List<String>,
        /** 默认顺序的侧栏各项，移动时要用。 */
        val sidebarDefaults: List<String> = emptyList(),
        /** “继续观看”和“接下来”合成了一行，[rows] 里没有“接下来”。 */
        val nextUpMerged: Boolean = false,
        /** “接下来”里不列超过几个月没看的剧；0 是一直列着。 */
        val nextUpMonths: Int = 0,
        /** 打开 Koi 时进入哪个媒体库；为 null 时是首页。 */
        val startLibraryId: String? = null,
    ) : HomeLayoutUiState {
        /** 打开 Koi 时可以进入的媒体库。 */
        val startLibraries: List<StartLibrary> = sidebar.mapNotNull { it.library }
    }
}

/**
 * 设置里的“首页和侧栏”：当前账号的首页各行和侧栏各项排什么顺序、显示哪些。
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
                        homeLayouts.layout(session.key).map { layout -> ready(session, loaded.value, layout) },
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, HomeLayoutUiState.Loading)

    internal fun onRowAction(key: String, action: RowAction) {
        val ready = uiState.value as? HomeLayoutUiState.Ready ?: return
        update(ready.accountKey) { layout ->
            // 连着按时界面还没跟上，位置要照刚存的算
            val index = layout.order(ready.defaultKeys).indexOf(key)
            when (action) {
                RowAction.TOGGLE -> layout.withRowShown(key, !layout.isRowShown(key))
                RowAction.PICTURES -> layout.withRowLandscape(key, key !in layout.landscapeRows)
                RowAction.REMOVE -> layout.withoutCustomRow(key)
                // 要先输入名字，见 [rename]
                RowAction.RENAME -> layout
                else -> action.target(index)?.takeIf { index >= 0 }
                    ?.let { layout.withRowMoved(key, ready.defaultKeys, it) } ?: layout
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

    internal fun setNextUpMonths(months: Int) {
        val ready = uiState.value as? HomeLayoutUiState.Ready ?: return
        update(ready.accountKey) { it.copy(nextUpMonths = months) }
    }

    internal fun onSidebarAction(key: String, action: RowAction) {
        val ready = uiState.value as? HomeLayoutUiState.Ready ?: return
        update(ready.accountKey) { layout ->
            val index = layout.sidebarKeys(ready.sidebarDefaults).indexOf(key)
            val target = action.target(index)
            when {
                index < 0 -> layout
                target == null -> layout.withSidebarShown(key, !layout.isSidebarShown(key))
                else -> layout.withSidebarMoved(key, ready.sidebarDefaults, target)
            }
        }
    }

    /** 打开 Koi 时进入 [id] 这个媒体库，为 null 时是首页。 */
    internal fun setStartLibrary(id: String?) {
        val ready = uiState.value as? HomeLayoutUiState.Ready ?: return
        val start = ready.startLibraries.firstOrNull { it.id == id }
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

    private fun ready(session: Session, libraries: List<MediaLibrary>, layout: HomeLayout): HomeLayoutUiState.Ready {
        val defaultKeys = layout.defaultKeys(libraries)
        val latest = libraries.associateBy { HomeRowKeys.latest(it.id) }
        val custom = layout.customRows.associateBy { it.key }
        val rows = layout.order(defaultKeys).map { key ->
            val shown = layout.isRowShown(key)
            val landscape = key in layout.landscapeRows
            when (key) {
                HomeRowKeys.CONTINUE_WATCHING -> HomeRowItem(key, HomeRowKind.CONTINUE_WATCHING, shown = shown)
                HomeRowKeys.NEXT_UP -> HomeRowItem(key, HomeRowKind.NEXT_UP, shown = shown)
                HomeRowKeys.FAVORITES -> HomeRowItem(key, HomeRowKind.FAVORITES, null, shown, landscape)
                HomeRowKeys.SUGGESTIONS -> HomeRowItem(key, HomeRowKind.SUGGESTIONS, null, shown, landscape)
                in custom -> custom.getValue(key).let { row ->
                    HomeRowItem(key, HomeRowKind.CUSTOM, row.name, shown, landscape.takeUnless { row.landscape })
                }
                else -> latest.getValue(key).let { library ->
                    val fixed = library.type.prefersLandscapeCards
                    HomeRowItem(key, HomeRowKind.LATEST, library.name, shown, landscape.takeUnless { fixed })
                }
            }
        }
        val starts = libraries.mapNotNull(StartLibrary::of).associateBy { it.id }
        val listed = libraries.filter { it.id in starts }
        // 账号不能用一起看时，侧栏里本来就没有它
        val canSyncPlay = (session.syncPlay ?: SyncPlayAccess.NONE) != SyncPlayAccess.NONE
        val sidebarDefaults = SidebarKeys.defaults(listed).filter { it != SidebarKeys.SYNC_PLAY || canSyncPlay }
        val sidebar = layout.sidebarKeys(sidebarDefaults)
            .map { key -> SidebarItem(key, layout.isSidebarShown(key), SidebarKeys.libraryId(key)?.let(starts::get)) }
        // 服务器上已经没有的，打开时会回到首页
        val start = layout.startLibrary?.id?.takeIf { it in starts }
        return HomeLayoutUiState.Ready(
            rows = rows,
            sidebar = sidebar,
            accountKey = session.key,
            defaultKeys = defaultKeys,
            sidebarDefaults = sidebarDefaults,
            nextUpMerged = layout.mergeNextUp,
            nextUpMonths = layout.nextUpMonths,
            startLibraryId = start,
        )
    }

    private companion object {
        /** 首页上一行标题放得下的长度。 */
        const val MAX_ROW_NAME = 40
    }
}
