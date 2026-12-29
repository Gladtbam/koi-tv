package io.github.gladtbam.koi.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.PageLoad
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import io.github.gladtbam.koi.core.model.WatchedItem
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 某一天看的，最近看的在前。 */
data class WatchedDay(val date: LocalDate, val items: List<WatchedItem>)

sealed interface WatchHistoryUiState {
    data object Loading : WatchHistoryUiState

    data class Error(val error: ServerError) : WatchHistoryUiState

    /** [days] 为空时还没有看过什么。[today] 是读取时的日期，用来写“今天”“昨天”。[moreFailed] 为 true 时后面的没读到，可以重试。 */
    data class Loaded(val today: LocalDate, val days: List<WatchedDay>, val moreFailed: Boolean = false) :
        WatchHistoryUiState
}

/**
 * 观看历史：当前账号看过和看了一半的，按天分组。先读一页，快翻到底时再接着读。
 *
 * 标记为没看过、重新播放以后在后台从头读到已经翻到的地方，页面不跳回开头。
 */
@HiltViewModel
class WatchHistoryViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    playbackEvents: PlaybackEvents,
) : ViewModel() {

    private val _uiState = MutableStateFlow<WatchHistoryUiState>(WatchHistoryUiState.Loading)
    val uiState: StateFlow<WatchHistoryUiState> = _uiState.asStateFlow()

    private var items: List<WatchedItem> = emptyList()

    /** 下一页从第几项开始；没有更多时为 null。 */
    private var nextStart: Int? = 0

    /** 已经向服务器要到第几项了。列出来的比这少，见 [WatchHistoryPage.of]。 */
    private var requested = 0
    private val pageLoad = PageLoad(viewModelScope)

    init {
        load()
        viewModelScope.launch { playbackEvents.refreshOnChange(_uiState) { pageLoad.refresh { refresh() } } }
    }

    fun retry() = load()

    private fun load() {
        items = emptyList()
        nextStart = 0
        requested = 0
        _uiState.value = WatchHistoryUiState.Loading
        pageLoad.load { readNext() }
    }

    /** 快翻到底了：接着读下一页。正在读、没有更多或者刚才没读到时什么也不做，没读到的由用户按重试。 */
    fun loadMore() {
        if ((_uiState.value as? WatchHistoryUiState.Loaded)?.moreFailed != true) retryLoadMore()
    }

    /** 后面的没读到，用户按了重试。 */
    fun retryLoadMore() {
        if (nextStart == null || pageLoad.isActive) return
        show()
        pageLoad.load { readNext() }
    }

    private suspend fun readNext() {
        val session = sessionRepository.activeSession.first() ?: return
        // 一页里可能大多是放过但不用列的，读到够一屏为止
        val before = items.size
        var pages = 0
        while (items.size - before < MIN_NEW_ITEMS &&
            pages++ < (if (items.isEmpty()) MAX_PAGES_WHILE_EMPTY else MAX_PAGES_AT_ONCE)
        ) {
            val start = nextStart ?: break
            val page = read(session, start, PAGE_SIZE)
            if (page == null) {
                // 前面读到的照样列出来
                if (items.isNotEmpty()) show(moreFailed = true)
                return
            }
            requested = start + PAGE_SIZE
            val known = items.size
            items = (items + page.items).distinctBy { it.item.id }
            // 一页全是前面有过的：服务器没理会从第几项开始，再读还是这些
            nextStart = page.nextStart.takeIf { page.items.isEmpty() || items.size > known }
        }
        show()
    }

    /** 出错时返回 null；一项都还没读到时整页显示错误。 */
    private suspend fun read(session: Session, start: Int, limit: Int): WatchHistoryPage? =
        when (val result = libraryService.watchHistory(session, start, limit)) {
            is ServerResult.Success -> result.value
            is ServerResult.Failure -> {
                when {
                    result.error == ServerError.SESSION_EXPIRED -> sessionRepository.expire(session)
                    items.isEmpty() && _uiState.value is WatchHistoryUiState.Loading ->
                        _uiState.value =
                            WatchHistoryUiState.Error(result.error)
                }
                null
            }
        }

    private suspend fun refresh() {
        if (_uiState.value !is WatchHistoryUiState.Loaded) return
        val session = sessionRepository.activeSession.first() ?: return
        // 翻得很远以后要重读的可能有几千项，分几次要：一次全要，弱盒子内存不够，服务器也可能超时
        val fresh = mutableListOf<WatchedItem>()
        var next: Int? = 0
        while (next != null && next < requested) {
            // 读的时候前面少了几项（在别处标记为没看过）的话，后面的会往前挪：和上一次重叠一些，不漏掉
            val start = (next - REFRESH_OVERLAP).coerceAtLeast(0)
            val page = read(session, start, minOf(REFRESH_SIZE, requested - start)) ?: return
            fresh += page.items
            next = page.nextStart
        }
        items = fresh.distinctBy { it.item.id }
        nextStart = next
        show()
    }

    private fun show(moreFailed: Boolean = false) {
        val zone = ZoneId.systemDefault()
        val days =
            items.groupBy { it.lastPlayed.atZone(zone).toLocalDate() }.map { (date, sameDay) ->
                WatchedDay(date, sameDay)
            }
        _uiState.value = WatchHistoryUiState.Loaded(LocalDate.now(zone), days, moreFailed)
    }

    internal companion object {
        const val PAGE_SIZE = 60

        /** 重读翻过的部分时一次要这么多。 */
        const val REFRESH_SIZE = 300

        /** 分几次重读时，后一次从前一次的末尾往前这么多项开始。 */
        const val REFRESH_OVERLAP = 10

        /** 一次至少多出这么多项，不够就接着读。 */
        const val MIN_NEW_ITEMS = 12

        /** 一次最多接着读这么多页，再往后的等用户翻到底时读。 */
        const val MAX_PAGES_AT_ONCE = 20

        /** 一项能列的都还没有时没法往下翻，多读一些；服务器不理会起始位置时也不能一直读。 */
        const val MAX_PAGES_WHILE_EMPTY = 100
    }
}
