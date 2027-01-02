package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.data.RefreshCause
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 媒体库页读内容的部分：分段读服务器上的列表，放进 [uiState]。
 *
 * [browse] 读从第几项开始的多少项；总数变了、按观看状态筛选时，字母跳转的名单也要重读，由 [onNamesChanged] 去读。
 */
internal class LibraryPages(
    private val scope: CoroutineScope,
    private val sessions: SessionRepository,
    private val uiState: MutableStateFlow<LibraryUiState>,
    private val browse: suspend (session: Session, view: LibraryView, start: Int, limit: Int) -> ServerResult<ItemPage>,
    private val onNamesChanged: () -> Unit,
) {
    /** 一行排得下几张卡片，由页面告诉。 */
    var columns = 1

    /** 同一时间只读一段内容：换排序、换筛选或跳转会取消正在读的那一页。 */
    private var loadJob: Job? = null

    /** [loadJob] 是后台刷新。 */
    private var refreshing = false

    /** 正在读的时候又有条目变了：这次读到的可能是变化之前的，读完再刷新一次。 */
    private var refreshAgain: RefreshCause? = null

    /** 后台刷新时滚到了头，要接着读的那一页；页面不会再说一次，刷新完由这里读。 */
    private var pageAfterRefresh: ((LibraryContent.Items) -> Unit)? = null
    private var jumpSerial = 0

    /** 从头读第一页，替换掉现在显示的内容。返回正在读的这一次。 */
    fun open(): Job {
        fetchWindow(0, PAGE_SIZE, focusItemId = null)
        return checkNotNull(loadJob)
    }

    /**
     * 跳到 [target]。已经读到时直接把焦点放过去；没读到时从那一页开始重新读一段，
     * 不把前面的全读一遍，上千项的媒体库跳到后面也只读一两页。
     */
    fun jumpTo(target: JumpTarget) {
        val content = uiState.value.content as? LibraryContent.Items
        if (content != null && content.items.any { it.id == target.itemId }) {
            uiState.update { it.copy(jumpFocus = JumpFocus(target.itemId, ++jumpSerial)) }
        } else {
            open(target)
        }
    }

    /** 焦点已经放到要跳到的条目上。 */
    fun onJumpFocused() = uiState.update { it.copy(jumpFocus = null) }

    /** 从 [target] 所在的那一段开始重新读，读到后把焦点放在它上面。 */
    private fun open(target: JumpTarget) {
        // 从整页的位置开始读：一页的数量是一行卡片数的整数倍，往回读前一页时卡片还在原来那一列。
        // 读两页：目标在第一页里，后面至少还有一页，滚动不会马上又要读
        val page = wholeRows(PAGE_SIZE)
        fetchWindow(target.serverIndex / page * page, page * 2, focusItemId = target.itemId)
    }

    /** 读下一页。正在读、已经读完时不动；上次读失败时要用户点了重试（[retry]）才再读。 */
    fun loadMore(retry: Boolean = false) {
        val content = uiState.value.content as? LibraryContent.Items ?: return
        if (retry || !content.loadMoreFailed) fetchNextPage(content)
    }

    /** 读前一页，同 [loadMore]。 */
    fun loadEarlier(retry: Boolean = false) {
        val content = uiState.value.content as? LibraryContent.Items ?: return
        if (retry || !content.loadEarlierFailed) fetchEarlierPage(content)
    }

    /** 不少于 [count]、正好排满若干行的数量。 */
    private fun wholeRows(count: Int): Int = (count + columns - 1) / columns * columns

    /** 读服务器列表里从 [start] 开始的 [limit] 项，替换掉现在显示的内容。 */
    private fun fetchWindow(start: Int, limit: Int, focusItemId: String?) {
        loadJob?.cancel()
        refreshAgain = null
        pageAfterRefresh = null
        val view = uiState.value.view
        launchLoad {
            val session = sessions.activeSession.first() ?: return@launchLoad
            when (val result = browse(session, view, start, limit)) {
                is ServerResult.Success -> {
                    // 跳转时服务器上的内容变少了、这一段是空的：从头再读
                    if (start > 0 && result.value.items.isEmpty()) {
                        fetchWindow(0, PAGE_SIZE, focusItemId = null)
                        return@launchLoad
                    }
                    uiState.update { state ->
                        state.copy(
                            content = result.value.toContent(start),
                            jumpFocus = focusItemId?.let { JumpFocus(it, ++jumpSerial) },
                        )
                    }
                }
                is ServerResult.Failure -> onFailure(session, result.error) {
                    uiState.update { it.copy(content = LibraryContent.Error(result.error), jumpFocus = null) }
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
        val view = uiState.value.view
        val start = content.nextIndex
        updateItems { it.copy(loadingMore = true, loadMoreFailed = false) }
        launchLoad {
            val session = sessions.activeSession.first() ?: return@launchLoad
            when (val result = browse(session, view, start, NEXT_PAGE_SIZE)) {
                is ServerResult.Success -> uiState.update { state ->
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
        val view = uiState.value.view
        val start = maxOf(0, content.startIndex - wholeRows(NEXT_PAGE_SIZE))
        val limit = content.startIndex - start
        updateItems { it.copy(loadingEarlier = true, loadEarlierFailed = false) }
        launchLoad {
            val session = sessions.activeSession.first() ?: return@launchLoad
            when (val result = browse(session, view, start, limit)) {
                is ServerResult.Success -> uiState.update { state ->
                    val current = state.content as? LibraryContent.Items ?: return@update state
                    state.copy(content = current.prepend(result.value, start).orEmpty())
                }
                is ServerResult.Failure -> onFailure(session, result.error) {
                    updateItems { it.copy(loadingEarlier = false, loadEarlierFailed = true) }
                }
            }
        }
    }

    /** 重新读一遍已经显示的那一段，替换掉原来的；读取失败时什么都不改。 */
    fun refresh(cause: RefreshCause) {
        if (loadJob?.isActive == true) {
            // 两种原因都有时按自己改的算，它总要刷新
            if (refreshAgain != RefreshCause.OWN_CHANGE) refreshAgain = cause
            return
        }
        val fromServer = cause == RefreshCause.SERVER_CHANGE
        val content = when (val shown = uiState.value.content) {
            is LibraryContent.Items -> shown
            // 刚建好的媒体库还是空的，打开着等它扫描；筛选后没有的不管，用户多半在改筛选条件
            LibraryContent.Empty if fromServer && !uiState.value.filter.isActive -> LibraryContent.Items(
                emptyList(),
                totalCount = 0,
                nextIndex = 0,
            )
            else -> return
        }
        val shownCount = content.nextIndex - content.startIndex
        // 滚过很多页以后重新读一遍要请求上千项，自己没改什么时不值得
        if (fromServer && shownCount > MAX_REFRESH_ITEMS) return
        val view = uiState.value.view
        // 按看没看过、只看收藏筛选时，看完或取消收藏的可能不再符合条件，字母跳转的名单也要跟着更新
        if (view.filter.played != PlayedFilter.ALL || view.filter.favoritesOnly) onNamesChanged()
        launchLoad(quiet = true) {
            val session = sessions.activeSession.first() ?: return@launchLoad
            val start = content.startIndex
            // 已经到底时多读一页：前面多了几部，最后几部（焦点可能就在上面）才不会被挤掉
            val limit = maxOf(shownCount + if (fromServer && !content.hasMore) PAGE_SIZE else 0, PAGE_SIZE)
            when (val result = browse(session, view, start, limit)) {
                is ServerResult.Success -> {
                    uiState.update { state ->
                        if (state.view == view &&
                            (state.content is LibraryContent.Items || state.content == LibraryContent.Empty)
                        ) {
                            state.copy(content = result.value.toContent(start))
                        } else {
                            state
                        }
                    }
                    // 从服务器删掉了一部、媒体库里多了几部时，字母跳转的位置也变了
                    if (result.value.totalCount != content.totalCount) onNamesChanged()
                }
                is ServerResult.Failure -> onFailure(session, result.error) {}
            }
        }
    }

    /** 读一段内容。[quiet] 为 true 时是后台刷新，不是用户在等的内容。 */
    private fun launchLoad(quiet: Boolean = false, block: suspend CoroutineScope.() -> Unit) {
        val job = scope.launch(start = CoroutineStart.LAZY, block = block)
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
            refresh(it)
            // 没有要刷新的时候，滚到头要的那一页还是要读
            if (loadJob?.isActive == true) return
        }
        val fetch = pageAfterRefresh ?: return
        pageAfterRefresh = null
        (uiState.value.content as? LibraryContent.Items)?.let(fetch)
    }

    /** 令牌失效时退出登录，其他错误交给 [otherwise]。 */
    private suspend fun onFailure(session: Session, error: ServerError, otherwise: () -> Unit) {
        if (error == ServerError.SESSION_EXPIRED) sessions.expire(session) else otherwise()
    }

    private inline fun updateItems(transform: (LibraryContent.Items) -> LibraryContent.Items) {
        uiState.update { state ->
            val content = state.content as? LibraryContent.Items ?: return@update state
            state.copy(content = transform(content))
        }
    }

    private companion object {
        /** 第一页大约 10 行海报，读得快。 */
        const val PAGE_SIZE = 60

        /** 接着读的每一页。多读一些和少读一些等的时间差不多，慢在一来一回上。 */
        const val NEXT_PAGE_SIZE = 180

        /** 显示着的比这多时，别处引起的变化不刷新。 */
        const val MAX_REFRESH_ITEMS = 600
    }
}
