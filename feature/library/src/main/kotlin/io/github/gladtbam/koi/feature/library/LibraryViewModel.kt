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
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.TitleFacet
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 这类媒体库能不能按类型、年份等筛选：电影库和剧集库的才有意义，按文件夹浏览时一层里的和整个库的对不上。 */
internal val BrowseKind.hasFilterOptions: Boolean get() = this == BrowseKind.MOVIES || this == BrowseKind.TV_SHOWS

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
    private val jumpIndexBuilder: JumpIndexBuilder,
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
                kind,
                view.sort,
                view.filter.withFacet(),
                start,
                limit,
                details = view.layout == LibraryLayout.LIST,
            )
        },
        onNamesChanged = { loadNames() },
    )

    /** 现在列的这些在不在首页上，见 [toggleHomeRow]。 */
    val onHome: StateFlow<Boolean> get() = homeRow.onHome

    private var namesJob: Job? = null
    private var optionsJob: Job? = null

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

    fun selectSort(sort: BrowseSort) = select(_uiState.value.view.copy(sort = sort))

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
    fun jumpTo(letter: Char) {
        val target = _uiState.value.jumpIndex?.targets?.get(letter) ?: return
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
        loadNames(after = pages.open())
    }

    /** 按名称排序时读全部名称，建字母跳转栏；读不到就不显示跳转栏，不影响浏览。 */
    private fun loadNames(after: Job? = null) {
        namesJob?.cancel()
        val view = _uiState.value.view
        if (view.sort != BrowseSort.NAME) return
        namesJob = viewModelScope.launch {
            after?.join()
            val session = sessionRepository.activeSession.first() ?: return@launch
            val result = libraryService.browseNames(session, parentId, kind, view.sort, view.filter.withFacet())
            if (result !is ServerResult.Success) return@launch
            val names = result.value
            val index = jumpIndexBuilder.build(names).takeIf { names.size >= MIN_JUMP_ITEMS && it.targets.size >= 2 }
            _uiState.update { state ->
                if (state.view == view) state.copy(jumpIndex = index) else state
            }
        }
    }

    private fun BrowseFilter.withFacet(): BrowseFilter = facet?.narrow(this) ?: this

    /**
     * 读类型、年份这些筛选条件，读过了就不再读。打开筛选面板时，上次没读到的再读一次。
     * 上次选的、现在媒体库里已经没有的条件去掉，重新列出内容。
     */
    fun loadFilterOptions() {
        if (!kind.hasFilterOptions || _uiState.value.filterOptions != null || optionsJob?.isActive == true) return
        _uiState.update { it.copy(filterOptionsFailed = false) }
        optionsJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            when (val result = libraryService.filterOptions(session, parentId, kind)) {
                is ServerResult.Failure -> _uiState.update { it.copy(filterOptionsFailed = true) }
                is ServerResult.Success -> {
                    restoring.join()
                    _uiState.update { it.copy(filterOptions = result.value.withChosen(it.filter)) }
                    changeFilter { result.value.withoutMissing(it, kind) }
                }
            }
        }
    }

    private companion object {
        /** 少于这么多项时不显示跳转栏，大约 5 行海报，滚一滚就到了。 */
        const val MIN_JUMP_ITEMS = 30
    }
}
