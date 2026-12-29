package io.github.gladtbam.koi.feature.home

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.HomeRowKeys
import io.github.gladtbam.koi.core.data.HomeSuggestions
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.NewItems
import io.github.gladtbam.koi.core.data.NextUp
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.RefreshCause
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.SignOut
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import javax.inject.Inject
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class HomeUiState(
    val accountName: String = "",
    val serverName: String = "",
    val content: HomeContent = HomeContent.Loading,
    val loggingOut: Boolean = false,
    /** 新入库的，只在 [HomeRow.Items.marksNew] 的行里标出来，见 [NewItems]。 */
    val newItems: Set<String> = emptySet(),
)

sealed interface HomeContent {
    data object Loading : HomeContent

    /** 服务器上没有用户能访问的媒体库。 */
    data object Empty : HomeContent

    /** 有媒体库，但没有继续观看、接下来，也没有新添加的内容。媒体库从左侧导航打开。 */
    data object NothingToShow : HomeContent

    /** 首页的每一行都在设置里设成了不显示。 */
    data object AllRowsHidden : HomeContent

    data class Error(val error: ServerError) : HomeContent

    data class Rows(val rows: List<HomeRow>) : HomeContent
}

/** 首页的一行。 */
@Immutable
sealed interface HomeRow {
    /** 在列表里的唯一标识，用来保持滚动和焦点位置。 */
    val key: String

    data class Items(
        override val key: String,
        val title: RowTitle,
        val style: CardStyle,
        val items: List<MediaItem>,
        /** 自己加的行没列完时是这一行，最后放一张“查看全部”。 */
        val more: CustomHomeRow? = null,
    ) : HomeRow {
        /** 这一行要不要标出新入库的：收藏、推荐和自己加的行不是为了看有什么新的，不标。 */
        val marksNew: Boolean get() = title == RowTitle.ContinueWatching || title == RowTitle.NextUp ||
            title is RowTitle.Latest
    }
}

sealed interface RowTitle {
    data object ContinueWatching : RowTitle
    data object NextUp : RowTitle
    data object Favorites : RowTitle
    data object Suggestions : RowTitle
    data class Latest(val libraryName: String) : RowTitle
    data class Custom(val name: String) : RowTitle
}

enum class CardStyle {
    /** 竖版海报，2:3。 */
    POSTER,

    /** 横版缩略图，16:9。 */
    THUMB,
}

/**
 * 首页按顺序显示：继续观看、接下来、收藏、推荐，每个视频库最近添加的内容，以及自己加的行（[CustomHomeRow]）。
 * 顺序和显示哪些行可以在设置里按账号调整（[HomeLayoutRepository]），不显示的行不向服务器要。
 *
 * 媒体库列表读取失败时整页显示错误；其他行失败只是不显示那一行，后台刷新时保留那一行原来的内容。
 * 任何一个请求发现令牌失效，就删掉本地会话，应用随之回到登录流程。
 * 播放结束、收藏或标记看过以后在后台刷新，让“继续观看”、进度条和收藏跟上；在别的设备上看了什么、
 * 媒体库里多了什么时也刷新。
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    private val signOut: SignOut,
    playbackEvents: PlaybackEvents,
    private val mediaLibraries: MediaLibraries,
    private val homeLayouts: HomeLayoutRepository,
    private val suggestions: HomeSuggestions,
    private val nextUp: NextUp,
    private val newItems: NewItems,
    private val localNetwork: LocalNetworkAccess,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        refresh()
        viewModelScope.launch {
            // 在设置里给账号改了名字
            val key = sessionRepository.activeSession.filterNotNull().first().key
            sessionRepository.activeSession.collect { session ->
                if (session?.key == key) _uiState.update { it.copy(accountName = session.displayName) }
            }
        }
        viewModelScope.launch {
            // 在设置里改了首页的行：回到首页时已经按新的布局排好。只改了侧栏、屏保时不用重新读，连着移动几次只读一遍
            val session = sessionRepository.activeSession.first() ?: return@launch
            homeLayouts.layout(session.key)
                .map { it.copy(hiddenLibraries = emptySet(), screensaverExcluded = emptySet()) }
                .distinctUntilChanged()
                .drop(1)
                .debounce(LAYOUT_SETTLE_MS)
                .collect { refresh(quiet = true) }
        }
        viewModelScope.launch {
            playbackEvents.refreshOnChange(_uiState) { cause ->
                val fromServer = cause == RefreshCause.SERVER_CHANGE
                // 第一次还没读完时不用打断，这时读到的就是新的
                if (fromServer && _uiState.value.content == HomeContent.Loading &&
                    loadJob?.isActive == true
                ) {
                    return@refreshOnChange
                }
                refresh(quiet = true, keepSuggestions = fromServer)
            }
        }
    }

    fun refresh() = refresh(quiet = false)

    /** 连不上时用户按了重试：服务器在局域网里、又没有允许连接局域网时，再问一次。 */
    fun retry() {
        viewModelScope.launch {
            sessionRepository.activeSession.first()?.let { localNetwork.request(it.server.baseUrl) }
            refresh()
        }
    }

    /** 上一次读时，合成的那一行里哪几部分没读到，见 [mergedRow]。 */
    private var missedBefore = emptySet<Int>()

    /**
     * [quiet] 为 true 时是后台刷新：页面照原样留着，读取失败也不变，不显示加载中和错误。
     * [keepSuggestions] 为 true 时“推荐”还是原来那一批。
     */
    private fun refresh(quiet: Boolean, keepSuggestions: Boolean = false) {
        if (_uiState.value.loggingOut) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            _uiState.update {
                it.copy(
                    accountName = session.displayName,
                    serverName = session.server.name,
                    // 已经有内容时刷新不清空，避免画面闪一下
                    content = if (quiet || it.content is HomeContent.Rows) it.content else HomeContent.Loading,
                )
            }
            var marked = false
            load(session, keepFailedRows = quiet, keepSuggestions) { loaded ->
                _uiState.update {
                    val keep = quiet && loaded is HomeContent.Error && it.content != HomeContent.Loading
                    if (keep) it else it.copy(content = loaded)
                }
                // 各行都出来了再问哪些是新的，不和它们抢；没读到时原来标着的不变
                if (!marked && loaded is HomeContent.Rows && loaded.rows.any { it is HomeRow.Items && it.marksNew }) {
                    marked = true
                    launch { newItems.get(session)?.let { ids -> _uiState.update { it.copy(newItems = ids) } } }
                }
            }
        }
    }

    fun logout() {
        if (_uiState.value.loggingOut) return
        _uiState.update { it.copy(loggingOut = true) }
        loadJob?.cancel()
        viewModelScope.launch {
            signOut(sessionRepository.activeSession.first() ?: return@launch)
        }
    }

    /**
     * 读取首页内容，交给 [show]；令牌失效时删掉会话。
     *
     * [keepFailedRows] 为 true 时，这次没读到的行继续显示原来的内容。
     * 推荐常常比其他行慢：不等它，先显示其他行，读到了再补上；自己加的行只等一小会儿，同样再补上。
     * 首页上已经有这一行时才一起换，免得它消失一下又出来。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun load(
        session: Session,
        keepFailedRows: Boolean,
        keepSuggestions: Boolean,
        show: (HomeContent) -> Unit,
    ) = coroutineScope {
        val shown = (_uiState.value.content as? HomeContent.Rows)?.rows.orEmpty().associateBy { it.key }
        val hasSuggestions = HomeRowKeys.SUGGESTIONS in shown
        val fallback = if (keepFailedRows) shown else emptyMap()
        val layout = homeLayouts.layout(session.key).first()

        /** 这一行要显示才向服务器要。 */
        fun <T> fetchIf(key: String, block: suspend () -> ServerResult<T>): Deferred<ServerResult<T>>? =
            if (layout.isRowShown(key)) async { block() } else null

        // 和左侧导航共用一次读取
        val librariesCall = async { mediaLibraries.get(session) }
        val resumeCall = fetchIf(HomeRowKeys.CONTINUE_WATCHING) { libraryService.resumeItems(session, RESUME_LIMIT) }
        val merged = layout.mergeNextUp
        val nextUpCall =
            fetchIf(if (merged) HomeRowKeys.CONTINUE_WATCHING else HomeRowKeys.NEXT_UP) {
                nextUp.get(session, NEXT_UP_LIMIT)
            }
        val historyCall = if (merged) {
            fetchIf(HomeRowKeys.CONTINUE_WATCHING) { libraryService.watchHistory(session, 0, HISTORY_LIMIT) }
        } else {
            null
        }
        val favoritesCall = fetchIf(HomeRowKeys.FAVORITES) { libraryService.favorites(session, FAVORITES_LIMIT) }
        val suggestionsCall = fetchIf(HomeRowKeys.SUGGESTIONS) { suggestions.get(session, keepSuggestions) }
        val customCalls = layout.customRows.mapNotNull { row ->
            fetchIf(row.key) {
                libraryService.browse(session, row.parentId, row.kind, row.sort, row.filter, 0, CUSTOM_LIMIT)
            }
                ?.let { row to it }
        }

        val libraries = when (val result = librariesCall.await()) {
            is ServerResult.Success -> result.value
            is ServerResult.Failure -> {
                (
                    listOfNotNull(resumeCall, nextUpCall, historyCall, favoritesCall, suggestionsCall) +
                        customCalls.map { it.second }
                    ).forEach { it.cancel() }
                if (result.error == ServerError.SESSION_EXPIRED) {
                    sessionRepository.expire(session)
                } else {
                    show(HomeContent.Error(result.error))
                }
                return@coroutineScope
            }
        }
        val latestCalls = libraries.filter { it.type.isVideo }.mapNotNull { library ->
            fetchIf(HomeRowKeys.latest(library.id)) { libraryService.latestItems(session, library, LATEST_LIMIT) }
                ?.let { library to it }
        }
        val resume = resumeCall?.await()
        val following = nextUpCall?.await()
        val favorites = favoritesCall?.await()
        val latest = latestCalls.map { (library, call) -> library to call.await() }
        // 自己加的行有的很慢（几千部的文件夹按评分排），不能因为它们整页都不显示
        withTimeoutOrNull(CUSTOM_WAIT_MS) { customCalls.forEach { it.second.await() } }
        customCalls.forEach { (row, call) -> if (row.key in shown) call.await() }

        // 自己加的行不算：合集后来不让这个账号看了，有的服务器回的也是“没登录”，不能因此退出账号
        val own = listOfNotNull(resume, following, favorites) + latest.map { it.second }
        if (own.any { it.isExpired }) {
            suggestionsCall?.cancel()
            customCalls.forEach { it.second.cancel() }
            sessionRepository.expire(session)
            return@coroutineScope
        }
        val defaultKeys = layout.defaultKeys(libraries)
        val continued = if (merged) {
            mergedRow(
                session,
                resume,
                following,
                historyCall?.await(),
                hasOld = HomeRowKeys.CONTINUE_WATCHING in fallback,
            )
        } else {
            resume
        }

        /** 到现在为止读到的各行。 */
        fun built() = buildMap {
            putItemsRow(HomeRowKeys.CONTINUE_WATCHING, RowTitle.ContinueWatching, CardStyle.THUMB, continued, fallback)
            if (!merged) putItemsRow(HomeRowKeys.NEXT_UP, RowTitle.NextUp, CardStyle.THUMB, following, fallback)
            putItemsRow(HomeRowKeys.FAVORITES, RowTitle.Favorites, CardStyle.POSTER, favorites, fallback)
            for ((library, result) in latest) {
                putItemsRow(
                    HomeRowKeys.latest(library.id),
                    RowTitle.Latest(library.name),
                    library.type.latestStyle,
                    result,
                    fallback,
                )
            }
            for ((row, call) in customCalls) if (call.isCompleted) putCustomRow(row, call.getCompleted(), fallback)
        }
        fun rows(built: Map<String, HomeRow>) = layout.order(defaultKeys).mapNotNull { built[it] }

        fun showSoFar() {
            val rows = rows(shown.filterKeys { it == HomeRowKeys.SUGGESTIONS } + built())
            if (rows.isNotEmpty()) show(HomeContent.Rows(rows))
        }

        if (customCalls.any { it.second.isActive }) {
            showSoFar()
            customCalls.forEach { it.second.await() }
        }
        if (!hasSuggestions && suggestionsCall?.isActive == true) showSoFar()
        val suggested = suggestionsCall?.await()
        if (suggested?.isExpired == true) {
            sessionRepository.expire(session)
            return@coroutineScope
        }
        val rows =
            rows(
                built() + buildMap {
                    putItemsRow(HomeRowKeys.SUGGESTIONS, RowTitle.Suggestions, CardStyle.POSTER, suggested, fallback)
                },
            )
        show(
            when {
                libraries.isEmpty() -> HomeContent.Empty
                defaultKeys.none(layout::isRowShown) -> HomeContent.AllRowsHidden
                rows.isNotEmpty() -> HomeContent.Rows(rows)
                // 一行也没有：有读取失败的就显示错误、可以重试，不然就是真的没有内容
                else -> (own + listOfNotNull(suggested)).firstNotNullOfOrNull { (it as? ServerResult.Failure)?.error }
                    ?.let { HomeContent.Error(it) }
                    ?: HomeContent.NothingToShow
            },
        )
    }

    /**
     * “继续观看”和“接下来”合成的一行。有一边、或者观看历史没读到时，原来有这一行（[hasOld]）就留着原来的，
     * 没有就先显示读到的。同一部分接着又没读到时不再留：服务器在这个接口上一直出错的话，这一行会从此不再更新。
     */
    private suspend fun mergedRow(
        session: Session,
        resume: ServerResult<List<MediaItem>>?,
        following: ServerResult<List<MediaItem>>?,
        history: ServerResult<WatchHistoryPage>?,
        hasOld: Boolean,
    ): ServerResult<List<MediaItem>>? {
        val failed = listOf(resume, following, history).withIndex().filter { it.value.failedForNow }
        val missed = failed.mapTo(mutableSetOf()) { it.index }
        val keepsOld = hasOld && missed.isNotEmpty() && (resume.failedForNow || !missedBefore.containsAll(missed))
        missedBefore = missed
        if (resume == null || keepsOld) return failed.firstOrNull()?.value as? ServerResult.Failure
        return ServerResult.Success(
            nextUp.merge(
                session = session,
                resume = (resume as? ServerResult.Success)?.value.orEmpty(),
                nextUp = (following as? ServerResult.Success)?.value.orEmpty(),
                history = (history as? ServerResult.Success)?.value?.items.orEmpty(),
            ),
        )
    }

    /** [result] 为 null 表示这一行不显示，没有向服务器要；这次没读到时用 [fallback] 里原来的那一行。 */
    private fun MutableMap<String, HomeRow>.putItemsRow(
        key: String,
        title: RowTitle,
        style: CardStyle,
        result: ServerResult<List<MediaItem>>?,
        fallback: Map<String, HomeRow>,
    ) {
        if (result.failedForNow) fallback[key]?.let { put(key, it) }
        // 同一行里条目重复会让列表崩溃，去重一次
        val items = (result as? ServerResult.Success)?.value?.distinctBy { it.id }.orEmpty()
        if (items.isNotEmpty()) put(key, HomeRow.Items(key, title, style, items))
    }

    private fun MutableMap<String, HomeRow>.putCustomRow(
        row: CustomHomeRow,
        result: ServerResult<ItemPage>,
        fallback: Map<String, HomeRow>,
    ) {
        if (result.failedForNow) fallback[row.key]?.let { put(row.key, it) }
        val page = (result as? ServerResult.Success)?.value ?: return
        // 文件夹里可能有 Koi 打不开的（音乐、图片）
        val items = page.items.filter { it.type != MediaType.OTHER }.distinctBy { it.id }
        if (items.isEmpty()) return
        val style = if (row.landscape) CardStyle.THUMB else CardStyle.POSTER
        put(
            row.key,
            HomeRow.Items(
                row.key,
                RowTitle.Custom(row.name),
                style,
                items,
                row.takeIf { page.totalCount > page.items.size },
            ),
        )
    }

    /** 只是这次没读到，不是以后都读不到了（比如合集删掉了）。 */
    private val ServerResult<*>?.failedForNow: Boolean
        get() = this is ServerResult.Failure && error.isTemporary

    private val ServerResult<*>.isExpired: Boolean
        get() = this is ServerResult.Failure && error == ServerError.SESSION_EXPIRED

    private val LibraryType.latestStyle: CardStyle
        get() = if (prefersLandscapeCards) CardStyle.THUMB else CardStyle.POSTER

    internal companion object {
        /** 首页布局停下来这么久没再改，才按新的布局重新读。 */
        private const val LAYOUT_SETTLE_MS = 500L
        private const val RESUME_LIMIT = 12
        private const val NEXT_UP_LIMIT = 12

        /** 合成一行时用来排先后的观看历史，够找到首页上那几部剧最近看过的一集就行。 */
        private const val HISTORY_LIMIT = 100
        private const val FAVORITES_LIMIT = 24
        private const val LATEST_LIMIT = 16
        private const val CUSTOM_LIMIT = 20

        /** 自己加的行最多比其他行多等这么久。 */
        const val CUSTOM_WAIT_MS = 1_000L
    }
}
