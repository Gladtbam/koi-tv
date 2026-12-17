package io.github.gladtbam.koi.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryUiState(
    val sort: BrowseSort = BrowseSort.NAME,
    val content: LibraryContent = LibraryContent.Loading,
)

sealed interface LibraryContent {
    data object Loading : LibraryContent

    /** 媒体库里没有 Koi 能打开的内容。 */
    data object Empty : LibraryContent

    data class Error(val error: ServerError) : LibraryContent

    data class Items(
        val items: List<MediaItem>,
        /** 服务器上一共有多少项。 */
        val totalCount: Int,
        /**
         * 已经从服务器读到第几项，下一页从这里开始。
         * 读到的条目里 Koi 打不开的（音乐、图片等）不显示，所以可能比 [items] 的数量多。
         */
        val nextIndex: Int,
        val loadingMore: Boolean = false,
        /** 读下一页失败了；要用户点重试才再读，免得一直失败一直请求。 */
        val loadMoreFailed: Boolean = false,
    ) : LibraryContent {
        val hasMore: Boolean get() = nextIndex < totalCount
    }
}

/**
 * 媒体库页：分页列出媒体库、合集或文件夹里的内容，可以换排序。
 *
 * 快滚到底时读下一页。播放结束后在后台重新读一遍已经显示的内容，让进度和未看集数跟上；
 * 读取失败就保留原来的内容。令牌失效时删掉本地会话，应用随之回到登录流程。
 */
@HiltViewModel(assistedFactory = LibraryViewModel.Factory::class)
class LibraryViewModel @AssistedInject constructor(
    @Assisted private val parentId: String,
    @Assisted private val kind: BrowseKind,
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    playbackEvents: PlaybackEvents,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(parentId: String, kind: BrowseKind): LibraryViewModel
    }

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    /** 同一时间只有一个请求：换排序会取消正在读的那一页。 */
    private var loadJob: Job? = null

    init {
        load()
        viewModelScope.launch {
            playbackEvents.playbackStopped.collect { refreshQuietly() }
        }
    }

    fun retry() = load()

    fun selectSort(sort: BrowseSort) {
        if (sort == _uiState.value.sort) return
        _uiState.update { it.copy(sort = sort) }
        load()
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

    private fun load() {
        loadJob?.cancel()
        val sort = _uiState.value.sort
        _uiState.update { it.copy(content = LibraryContent.Loading) }
        loadJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            when (val result = libraryService.browse(session, parentId, kind, sort, 0, PAGE_SIZE)) {
                is ServerResult.Success -> _uiState.update { it.copy(content = result.value.toContent()) }
                is ServerResult.Failure -> onFailure(result.error) {
                    _uiState.update { it.copy(content = LibraryContent.Error(result.error)) }
                }
            }
        }
    }

    private fun fetchNextPage(content: LibraryContent.Items) {
        if (!content.hasMore || content.loadingMore || loadJob?.isActive == true) return
        val sort = _uiState.value.sort
        val start = content.nextIndex
        updateItems { it.copy(loadingMore = true, loadMoreFailed = false) }
        loadJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            when (val result = libraryService.browse(session, parentId, kind, sort, start, PAGE_SIZE)) {
                is ServerResult.Success -> _uiState.update { state ->
                    val current = state.content as? LibraryContent.Items ?: return@update state
                    state.copy(content = current.append(result.value, start).orEmpty())
                }
                is ServerResult.Failure -> onFailure(result.error) {
                    updateItems { it.copy(loadingMore = false, loadMoreFailed = true) }
                }
            }
        }
    }

    /** 重新读一遍已经显示的内容，替换掉原来的；读取失败时什么都不改。 */
    private fun refreshQuietly() {
        if (loadJob?.isActive == true) return
        val content = _uiState.value.content as? LibraryContent.Items ?: return
        val sort = _uiState.value.sort
        loadJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            val limit = maxOf(content.nextIndex, PAGE_SIZE)
            when (val result = libraryService.browse(session, parentId, kind, sort, 0, limit)) {
                is ServerResult.Success -> _uiState.update { state ->
                    if (state.sort == sort && state.content is LibraryContent.Items) {
                        state.copy(content = result.value.toContent())
                    } else {
                        state
                    }
                }
                is ServerResult.Failure -> onFailure(result.error) {}
            }
        }
    }

    private fun ItemPage.toContent(): LibraryContent =
        LibraryContent.Items(
            items = items.filter { it.canOpen }.distinctBy { it.id },
            // 一项都没读到时以读到的为准：服务器给的总数不对，也不会一直请求下一页
            totalCount = if (items.isEmpty()) 0 else totalCount,
            nextIndex = items.size,
        ).orEmpty()

    /** 全部读完了还是没有能打开的内容，就当作空的媒体库。 */
    private fun LibraryContent.Items.orEmpty(): LibraryContent =
        if (items.isEmpty() && !hasMore) LibraryContent.Empty else this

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

    /** 令牌失效时退出登录，其他错误交给 [otherwise]。 */
    private suspend fun onFailure(error: ServerError, otherwise: () -> Unit) {
        if (error == ServerError.SESSION_EXPIRED) sessionRepository.clearActive() else otherwise()
    }

    private inline fun updateItems(transform: (LibraryContent.Items) -> LibraryContent.Items) {
        _uiState.update { state ->
            val content = state.content as? LibraryContent.Items ?: return@update state
            state.copy(content = transform(content))
        }
    }

    private companion object {
        /** 一页 10 行海报。 */
        const val PAGE_SIZE = 60
    }
}

/** Koi 能打开的条目：视频和剧集进详情页，合集和文件夹进下一层媒体库页。 */
private val MediaItem.canOpen: Boolean get() = type != MediaType.OTHER
