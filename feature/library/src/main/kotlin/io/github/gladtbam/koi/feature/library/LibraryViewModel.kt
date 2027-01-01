package io.github.gladtbam.koi.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.HomeRowView
import io.github.gladtbam.koi.core.data.LibraryLayout
import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.data.LibraryViewRepository
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.PosterSizeSetting
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.TitleFacet
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 媒体库页：分页列出媒体库、合集或文件夹里的内容，可以换排序、按观看状态、类型和年份等筛选，按名称排序时可以按首字母跳转。
 *
 * 快滚到底时读下一页，跳到后面的字母后往回滚时读前一页。播放结束后、媒体库里有变化时在后台重新读一遍已经显示的内容，
 * 让进度、未看集数和新加的跟上；读取失败就保留原来的内容。令牌失效时删掉本地会话，应用随之回到登录流程。
 */
@HiltViewModel(assistedFactory = LibraryViewModel.Factory::class)
class LibraryViewModel @AssistedInject constructor(
    @Assisted private val parentId: String,
    @Assisted private val kind: BrowseKind,
    @Assisted private val facet: TitleFacet?,
    @Assisted opened: HomeRowView?,
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    playbackEvents: PlaybackEvents,
    jumpIndexBuilder: JumpIndexBuilder,
    homeLayouts: HomeLayoutRepository,
    libraryViews: LibraryViewRepository,
    posterSizeSetting: PosterSizeSetting,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        /**
         * [facet] 不为 null 时只列这一类，用户另外选的筛选条件加在它上面。
         * [opened] 是从首页的一行打开时，那一行的排序和筛选。
         */
        fun create(parentId: String, kind: BrowseKind, facet: TitleFacet?, opened: HomeRowView?): LibraryViewModel
    }

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    val posterSize: StateFlow<PosterSize> = posterSizeSetting.size

    private val homeRow =
        LibraryHomeRow(viewModelScope, sessionRepository, homeLayouts, parentId, kind, facet, _uiState.map { it.view })
    private val viewMemory = LibraryViewMemory(sessionRepository, libraryViews, parentId, facet, opened)

    /** 读内容的，见 [LibraryPages]。 */
    private val pages = LibraryPages(
        scope = viewModelScope,
        sessions = sessionRepository,
        uiState = _uiState,
        browse = { session, view, start, limit ->
            libraryService.browse(
                session,
                parentId,
                view.kindOf(kind),
                view.sort,
                view.filter.withFacet(),
                start,
                limit,
                details = view.layout == LibraryLayout.LIST,
                reversed = view.reversed,
            )
        },
        onNamesChanged = { names.load(sessionRepository) },
    )

    /** 现在列的这些在不在首页上，见 [toggleHomeRow]。 */
    val onHome: StateFlow<Boolean> get() = homeRow.onHome

    private val names = LibraryNames(kind, viewModelScope, jumpIndexBuilder, _uiState) { session, view ->
        val shown = view.kindOf(kind)
        libraryService.browseNames(session, parentId, shown, view.sort, view.filter.withFacet(), view.reversed)
    }

    private val filterOptions = LibraryFilterOptions(
        viewModelScope,
        sessionRepository,
        libraryService,
        parentId,
        kind,
        _uiState,
        restored = { restoring.join() },
        onMissing = ::changeFilter,
    )

    /** 读出上次选的排序、筛选和布局，开始读内容。 */
    private val restoring: Job

    init {
        restoring = viewModelScope.launch {
            val view = viewMemory.restore()
            _uiState.update { it.copy(view = view) }
            load()
        }
        loadFilterOptions()
        viewModelScope.launch {
            playbackEvents.refreshOnChange(_uiState, pages::refresh)
        }
    }

    fun retry() = load()

    /** 把现在列的这些加到首页成为一行，或者从首页去掉。[name] 是行的标题。 */
    fun toggleHomeRow(name: String, listName: String, landscape: Boolean) =
        homeRow.toggle(name, listName, landscape, _uiState.value.view)

    /** 再选一次正在用的排序就反过来。 */
    fun selectSort(sort: BrowseSort) =
        _uiState.value.view.let { select(it.copy(sort = sort, reversed = sort == it.sort && !it.reversed)) }

    /** 按服务器的文件夹看，或者换回整理好的海报，见 [inFolders]。 */
    fun selectFolders(folders: Boolean) =
        select(_uiState.value.view.let { if (folders) it.inFolders() else it.copy(folders = false) })

    fun changeFilter(change: (BrowseFilter) -> BrowseFilter) =
        _uiState.value.view.let { select(it.copy(filter = change(it.filter))) }

    /** 换成列表要重新读一遍：海报墙没有请求简介和集数。 */
    fun selectLayout(layout: LibraryLayout) = select(_uiState.value.view.copy(layout = layout))

    private fun select(view: LibraryView) {
        if (view == _uiState.value.view) return
        _uiState.update { it.copy(view = view) }
        viewModelScope.launch { viewMemory.remember(view) }
        load()
    }

    /** 快滚到底时调用。 */
    fun loadMore() = pages.loadMore()

    /** 下一页读取失败后，用户点了重试。 */
    fun retryLoadMore() = pages.loadMore(retry = true)

    /** 快滚到顶、前面还有没读的内容时调用。 */
    fun loadEarlier() = pages.loadEarlier()

    /** 前一页读取失败后，用户点了重试。 */
    fun retryLoadEarlier() = pages.loadEarlier(retry = true)

    /** 一行排得下几张卡片，由页面告诉。 */
    fun onColumns(count: Int) {
        pages.columns = count
    }

    /**
     * 跳到 [letter] 开头的第一项。已经读到时直接把焦点放过去；没读到时从那一页开始重新读一段，
     * 不把前面的全读一遍，上千项的媒体库跳到后面也只读一两页。
     */
    fun jumpTo(target: JumpTarget) {
        val content = _uiState.value.content as? LibraryContent.Items
        if (content != null && content.items.any { it.id == target.itemId }) {
            pages.focus(target.itemId)
            return
        }
        pages.open(target)
    }

    /** 跳转后焦点已经放到目标条目上。 */
    fun onJumpFocused() {
        _uiState.update { it.copy(jumpFocus = null) }
    }

    /** 从头读第一页；按名称排序时顺带读一遍全部名称，给字母跳转栏用。 */
    private fun load() {
        _uiState.update { it.copy(content = LibraryContent.Loading, jumpIndex = null, jumpFocus = null) }
        // 大的媒体库名称有几千个，先让第一屏出来
        names.load(sessionRepository, after = pages.open())
    }

    private fun BrowseFilter.withFacet(): BrowseFilter = facet?.narrow(this) ?: this

    /** 打开筛选面板时调用，见 [LibraryFilterOptions.load]。 */
    fun loadFilterOptions() = filterOptions.load()
}
