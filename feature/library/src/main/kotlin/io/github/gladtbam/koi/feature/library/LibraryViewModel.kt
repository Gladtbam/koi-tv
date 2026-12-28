package io.github.gladtbam.koi.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.HomeRowKeys
import io.github.gladtbam.koi.core.data.LibraryLayout
import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.data.LibraryViewRepository
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.PosterSizeSetting
import io.github.gladtbam.koi.core.data.RefreshCause
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleFacet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LibraryUiState(
    val view: LibraryView = LibraryView(),
    /** 能按哪些类型、年份等筛选。还没读到、读取失败或者这类媒体库没有这些条件时为 null。 */
    val filterOptions: FilterOptions? = null,
    /** 上一次没读到 [filterOptions]。 */
    val filterOptionsFailed: Boolean = false,
    /** 字母跳转栏。只在按名称排序、内容够多时有。 */
    val jumpIndex: JumpIndex? = null,
    /** 字母跳转后要把焦点放上去的条目，焦点放好后清掉。 */
    val jumpFocus: JumpFocus? = null,
    val content: LibraryContent = LibraryContent.Loading,
) {
    val sort: BrowseSort get() = view.sort
    val filter: BrowseFilter get() = view.filter
}

/** 字母跳转后要获得焦点的条目。[serial] 每次跳转都不同，连着跳到同一项也会再放一次焦点。 */
data class JumpFocus(val itemId: String, val serial: Int)

sealed interface LibraryContent {
    data object Loading : LibraryContent

    /** 媒体库里没有 Koi 能打开的内容，或者没有符合筛选条件的内容。 */
    data object Empty : LibraryContent

    data class Error(val error: ServerError) : LibraryContent

    /**
     * 服务器列表里从第 [startIndex] 项到第 [nextIndex] 项之前的内容。一般从头开始；
     * 跳到后面的字母时从那一段开始读，往回滚时再读前面的。
     */
    data class Items(
        val items: List<MediaItem>,
        /** 服务器上一共有多少项。 */
        val totalCount: Int,
        /** 已经显示的内容从服务器列表的第几项开始。 */
        val startIndex: Int = 0,
        /**
         * 已经从服务器读到第几项，下一页从这里开始。
         * 读到的条目里 Koi 打不开的（音乐、图片等）不显示，所以可能比 [startIndex] 加上 [items] 的数量多。
         */
        val nextIndex: Int,
        val loadingMore: Boolean = false,
        /** 读下一页失败了；要用户点重试才再读，免得一直失败一直请求。 */
        val loadMoreFailed: Boolean = false,
        val loadingEarlier: Boolean = false,
        /** 读前面一页失败了，同样要用户点重试。 */
        val loadEarlierFailed: Boolean = false,
    ) : LibraryContent {
        val hasMore: Boolean get() = nextIndex < totalCount
        val hasEarlier: Boolean get() = startIndex > 0
    }
}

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
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    playbackEvents: PlaybackEvents,
    private val jumpIndexBuilder: JumpIndexBuilder,
    private val homeLayouts: HomeLayoutRepository,
    private val libraryViews: LibraryViewRepository,
    posterSizeSetting: PosterSizeSetting,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        /** [facet] 不为 null 时只列这一类，用户另外选的筛选条件加在它上面。 */
        fun create(parentId: String, kind: BrowseKind, facet: TitleFacet?): LibraryViewModel
    }

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    val posterSize: StateFlow<PosterSize> = posterSizeSetting.size

    /** 这一页在不在首页上，见 [toggleHomeRow]。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val onHome: StateFlow<Boolean> = sessionRepository.activeSession
        .flatMapLatest { session ->
            if (session == null) flowOf(false) else homeLayouts.layout(session.key).map { it.hasCustomRow(HomeRowKeys.custom(parentId, facet)) }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** 同一时间只读一段内容：换排序、换筛选或跳转会取消正在读的那一页。 */
    private var loadJob: Job? = null

    /** [loadJob] 是后台刷新。 */
    private var refreshing = false

    /** 正在读的时候又有条目变了：这次读到的可能是变化之前的，读完再刷新一次。 */
    private var refreshAgain: RefreshCause? = null

    /** 后台刷新时滚到了头，要接着读的那一页；页面不会再说一次，刷新完由这里读。 */
    private var pageAfterRefresh: ((LibraryContent.Items) -> Unit)? = null
    private var namesJob: Job? = null
    private var optionsJob: Job? = null
    private var jumpSerial = 0

    /** 读出上次选的排序、筛选和布局，开始读内容。 */
    private val restoring: Job

    init {
        restoring = viewModelScope.launch {
            restoreView()
            load()
        }
        loadFilterOptions()
        viewModelScope.launch {
            playbackEvents.refreshOnChange(_uiState, ::refreshQuietly)
        }
    }

    fun retry() = load()

    /** 把这一页加到首页成为一行，或者从首页去掉。[title] 是行的标题；选的排序和筛选不带过去。 */
    fun toggleHomeRow(title: String, landscape: Boolean) {
        viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            val row = CustomHomeRow(parentId, title, kind, landscape, facet)
            homeLayouts.update(session.key) { if (it.hasCustomRow(row.key)) it.withoutCustomRow(row.key) else it.withCustomRow(row) }
        }
    }

    fun selectSort(sort: BrowseSort) = select(_uiState.value.view.copy(sort = sort))

    fun selectFilter(filter: BrowseFilter) = select(_uiState.value.view.copy(filter = filter))

    /** 换成列表要重新读一遍：海报墙没有请求简介和集数。 */
    fun selectLayout(layout: LibraryLayout) = select(_uiState.value.view.copy(layout = layout))

    private fun select(view: LibraryView) {
        if (view == _uiState.value.view) return
        _uiState.update { it.copy(view = view) }
        remember(view)
        load()
    }

    /** 用这个媒体库上次选的。看同类的页面（[facet]）布局跟着所在的媒体库，排序和筛选每次都从默认的开始。 */
    private suspend fun restoreView() {
        val session = sessionRepository.activeSession.first() ?: return
        val view = libraryViews.view(session.key, parentId)
        _uiState.update { it.copy(view = if (facet == null) view else LibraryView(layout = view.layout)) }
    }

    /** 看媒体库里某一类时不记；全部媒体库里的某一类（[parentId] 是空的）没有媒体库可跟，单独记布局。选完马上离开页面也要存上。 */
    private fun remember(chosen: LibraryView) {
        if (facet != null && parentId.isNotEmpty()) return
        viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            withContext(NonCancellable) { libraryViews.remember(session.key, parentId, if (facet == null) chosen else LibraryView(layout = chosen.layout)) }
        }
    }

    /** 快滚到底时调用。正在读、已经读完或者上次读失败时不动。 */
    fun loadMore() {
        val content = _uiState.value.content as? LibraryContent.Items ?: return
        if (content.loadMoreFailed) return
        fetchNextPage(content)
    }

    /** 下一页读取失败后，用户点了重试。 */
    fun retryLoadMore() {
        val content = _uiState.value.content as? LibraryContent.Items ?: return
        fetchNextPage(content)
    }

    /** 快滚到顶、前面还有没读的内容时调用。正在读或者上次读失败时不动。 */
    fun loadEarlier() {
        val content = _uiState.value.content as? LibraryContent.Items ?: return
        if (content.loadEarlierFailed) return
        fetchEarlierPage(content)
    }

    /** 前一页读取失败后，用户点了重试。 */
    fun retryLoadEarlier() {
        val content = _uiState.value.content as? LibraryContent.Items ?: return
        fetchEarlierPage(content)
    }

    /**
     * 跳到 [letter] 开头的第一项。已经读到时直接把焦点放过去；没读到时从那一页开始重新读一段，
     * 不把前面的全读一遍，上千项的媒体库跳到后面也只读一两页。
     */
    fun jumpTo(letter: Char) {
        val target = _uiState.value.jumpIndex?.targets?.get(letter) ?: return
        val content = _uiState.value.content as? LibraryContent.Items
        if (content != null && content.items.any { it.id == target.itemId }) {
            _uiState.update { it.copy(jumpFocus = JumpFocus(target.itemId, ++jumpSerial)) }
            return
        }
        // 从整页的位置开始读：一页的数量是一行卡片数的整数倍，往回读前一页时卡片还在原来那一列。
        // 读两页：目标在第一页里，后面至少还有一页，滚动不会马上又要读
        val page = wholeRows()
        fetchWindow(target.serverIndex / page * page, page * 2, focusItemId = target.itemId)
    }

    /** 一行排得下几张卡片，由页面告诉。 */
    fun onColumns(count: Int) {
        columns = count
    }

    private var columns = 1

    /** 差不多一页、正好排满若干行的数量。 */
    private fun wholeRows(): Int = (PAGE_SIZE + columns - 1) / columns * columns

    /** 跳转后焦点已经放到目标条目上。 */
    fun onJumpFocused() {
        _uiState.update { it.copy(jumpFocus = null) }
    }

    /** 从头读第一页；按名称排序时顺带读一遍全部名称，给字母跳转栏用。 */
    private fun load() {
        _uiState.update { it.copy(content = LibraryContent.Loading, jumpIndex = null, jumpFocus = null) }
        fetchWindow(0, PAGE_SIZE, focusItemId = null)
        // 大的媒体库名称有几千个，先让第一屏出来
        loadNames(after = loadJob)
    }

    /** 读服务器列表里从 [start] 开始的 [limit] 项，替换掉现在显示的内容。 */
    private fun fetchWindow(start: Int, limit: Int, focusItemId: String?) {
        loadJob?.cancel()
        refreshAgain = null
        pageAfterRefresh = null
        val view = _uiState.value.view
        launchLoad {
            val session = sessionRepository.activeSession.first() ?: return@launchLoad
            when (val result = browse(session, view, start, limit)) {
                is ServerResult.Success -> {
                    // 跳转时服务器上的内容变少了、这一段是空的：从头再读
                    if (start > 0 && result.value.items.isEmpty()) {
                        fetchWindow(0, PAGE_SIZE, focusItemId = null)
                        return@launchLoad
                    }
                    _uiState.update { state ->
                        state.copy(
                            content = result.value.toContent(start),
                            jumpFocus = focusItemId?.let { JumpFocus(it, ++jumpSerial) },
                        )
                    }
                }
                is ServerResult.Failure -> onFailure(session, result.error) {
                    _uiState.update { it.copy(content = LibraryContent.Error(result.error), jumpFocus = null) }
                }
            }
        }
    }

    private fun fetchNextPage(content: LibraryContent.Items) {
        if (!content.hasMore || content.loadingMore) return
        if (loadJob?.isActive == true) {
            if (refreshing) pageAfterRefresh = ::fetchNextPage
            return
        }
        val view = _uiState.value.view
        val start = content.nextIndex
        updateItems { it.copy(loadingMore = true, loadMoreFailed = false) }
        launchLoad {
            val session = sessionRepository.activeSession.first() ?: return@launchLoad
            when (val result = browse(session, view, start, PAGE_SIZE)) {
                is ServerResult.Success -> _uiState.update { state ->
                    val current = state.content as? LibraryContent.Items ?: return@update state
                    state.copy(content = current.append(result.value, start).orEmpty())
                }
                is ServerResult.Failure -> onFailure(session, result.error) {
                    updateItems { it.copy(loadingMore = false, loadMoreFailed = true) }
                }
            }
        }
    }

    private fun fetchEarlierPage(content: LibraryContent.Items) {
        if (!content.hasEarlier || content.loadingEarlier) return
        if (loadJob?.isActive == true) {
            if (refreshing) pageAfterRefresh = ::fetchEarlierPage
            return
        }
        val view = _uiState.value.view
        val start = maxOf(0, content.startIndex - wholeRows())
        val limit = content.startIndex - start
        updateItems { it.copy(loadingEarlier = true, loadEarlierFailed = false) }
        launchLoad {
            val session = sessionRepository.activeSession.first() ?: return@launchLoad
            when (val result = browse(session, view, start, limit)) {
                is ServerResult.Success -> _uiState.update { state ->
                    val current = state.content as? LibraryContent.Items ?: return@update state
                    state.copy(content = current.prepend(result.value, start))
                }
                is ServerResult.Failure -> onFailure(session, result.error) {
                    updateItems { it.copy(loadingEarlier = false, loadEarlierFailed = true) }
                }
            }
        }
    }

    /** 重新读一遍已经显示的那一段，替换掉原来的；读取失败时什么都不改。 */
    private fun refreshQuietly(cause: RefreshCause) {
        if (loadJob?.isActive == true) {
            // 两种原因都有时按自己改的算，它总要刷新
            if (refreshAgain != RefreshCause.OWN_CHANGE) refreshAgain = cause
            return
        }
        val fromServer = cause == RefreshCause.SERVER_CHANGE
        val content = when (val shown = _uiState.value.content) {
            is LibraryContent.Items -> shown
            // 刚建好的媒体库还是空的，打开着等它扫描；筛选后没有的不管，用户多半在改筛选条件
            LibraryContent.Empty if fromServer && !_uiState.value.filter.isActive -> LibraryContent.Items(emptyList(), totalCount = 0, nextIndex = 0)
            else -> return
        }
        val shownCount = content.nextIndex - content.startIndex
        // 滚过很多页以后重新读一遍要请求上千项，自己没改什么时不值得
        if (fromServer && shownCount > MAX_REFRESH_ITEMS) return
        val view = _uiState.value.view
        // 按看没看过、只看收藏筛选时，看完或取消收藏的可能不再符合条件，字母跳转的名单也要跟着更新
        if (view.filter.played != PlayedFilter.ALL || view.filter.favoritesOnly) loadNames()
        launchLoad(quiet = true) {
            val session = sessionRepository.activeSession.first() ?: return@launchLoad
            val start = content.startIndex
            // 已经到底时多读一页：前面多了几部，最后几部（焦点可能就在上面）才不会被挤掉
            val limit = maxOf(shownCount + if (fromServer && !content.hasMore) PAGE_SIZE else 0, PAGE_SIZE)
            when (val result = browse(session, view, start, limit)) {
                is ServerResult.Success -> {
                    _uiState.update { state ->
                        if (state.view == view && (state.content is LibraryContent.Items || state.content == LibraryContent.Empty)) {
                            state.copy(content = result.value.toContent(start))
                        } else {
                            state
                        }
                    }
                    // 从服务器删掉了一部、媒体库里多了几部时，字母跳转的位置也变了
                    if (result.value.totalCount != content.totalCount) loadNames()
                }
                is ServerResult.Failure -> onFailure(session, result.error) {}
            }
        }
    }

    /** 读一段内容。[quiet] 为 true 时是后台刷新，不是用户在等的内容。 */
    private fun launchLoad(quiet: Boolean = false, block: suspend CoroutineScope.() -> Unit) {
        val job = viewModelScope.launch(start = CoroutineStart.LAZY, block = block)
        loadJob = job
        refreshing = quiet
        // 被取消时不补：取消它的会从头读
        job.invokeOnCompletion { cause -> if (cause == null && loadJob === job) catchUp() }
        job.start()
    }

    /** 刚才读的时候没能做的现在补上：先刷新，再接着读滚到头要的那一页。 */
    private fun catchUp() {
        refreshAgain?.let {
            refreshAgain = null
            refreshQuietly(it)
            // 没有要刷新的时候，滚到头要的那一页还是要读
            if (loadJob?.isActive == true) return
        }
        val fetch = pageAfterRefresh ?: return
        pageAfterRefresh = null
        (_uiState.value.content as? LibraryContent.Items)?.let(fetch)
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

    private suspend fun browse(session: Session, view: LibraryView, start: Int, limit: Int): ServerResult<ItemPage> =
        libraryService.browse(session, parentId, kind, view.sort, view.filter.withFacet(), start, limit, details = view.layout == LibraryLayout.LIST)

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
                    _uiState.update { it.copy(filterOptions = result.value) }
                    selectFilter(result.value.withoutMissing(_uiState.value.filter, kind))
                }
            }
        }
    }

    private fun ItemPage.toContent(start: Int): LibraryContent {
        val received = start + items.size
        return LibraryContent.Items(
            items = items.filter { it.canOpen }.distinctBy { it.id },
            // 一项都没读到时以读到的为准：服务器给的总数不对，也不会一直请求下一页
            totalCount = if (items.isEmpty()) received else totalCount,
            startIndex = start,
            nextIndex = received,
        ).orEmpty()
    }

    /** 前后都读完了还是没有能打开的内容，就当作空的媒体库。 */
    private fun LibraryContent.Items.orEmpty(): LibraryContent =
        if (items.isEmpty() && !hasMore && !hasEarlier) LibraryContent.Empty else this

    private fun LibraryContent.Items.append(page: ItemPage, start: Int): LibraryContent.Items {
        val received = start + page.items.size
        return copy(
            // 前面的内容在读的过程中可能有增减，同一项出现两次会让列表崩溃，去重一次
            items = (items + page.items.filter { it.canOpen }).distinctBy { it.id },
            // 这一页是空的就到此为止，免得服务器给的总数不对时一直请求
            totalCount = if (page.items.isEmpty()) received else page.totalCount,
            nextIndex = received,
            loadingMore = false,
            loadMoreFailed = false,
        )
    }

    private fun LibraryContent.Items.prepend(page: ItemPage, start: Int): LibraryContent.Items {
        // 已经显示的条目不动，焦点和滚动位置才不会跳；前一页里和它们重复的去掉
        val shown = items.mapTo(HashSet()) { it.id }
        val earlier = page.items.filter { it.canOpen && it.id !in shown }.distinctBy { it.id }
        return copy(
            items = earlier + items,
            startIndex = start,
            loadingEarlier = false,
            loadEarlierFailed = false,
        )
    }

    /** 令牌失效时退出登录，其他错误交给 [otherwise]。 */
    private suspend fun onFailure(session: Session, error: ServerError, otherwise: () -> Unit) {
        if (error == ServerError.SESSION_EXPIRED) sessionRepository.expire(session.key) else otherwise()
    }

    private inline fun updateItems(transform: (LibraryContent.Items) -> LibraryContent.Items) {
        _uiState.update { state ->
            val content = state.content as? LibraryContent.Items ?: return@update state
            state.copy(content = transform(content))
        }
    }

    private companion object {
        /** 一页大约 10 行海报。 */
        const val PAGE_SIZE = 60

        /** 显示着的比这多时，别处引起的变化不刷新。 */
        const val MAX_REFRESH_ITEMS = 600

        /** 少于这么多项时不显示跳转栏，大约 5 行海报，滚一滚就到了。 */
        const val MIN_JUMP_ITEMS = 30
    }
}

/** Koi 能打开的条目：视频和剧集进详情页，合集和文件夹进下一层媒体库页。 */
private val MediaItem.canOpen: Boolean get() = type != MediaType.OTHER
