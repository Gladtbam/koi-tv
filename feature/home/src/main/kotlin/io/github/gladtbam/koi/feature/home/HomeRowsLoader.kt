package io.github.gladtbam.koi.feature.home

import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.HomeRowKeys
import io.github.gladtbam.koi.core.data.HomeSuggestions
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.NextUp
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 读首页的各行，见 [load]。 */
internal class HomeRowsLoader(
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    private val mediaLibraries: MediaLibraries,
    private val homeLayouts: HomeLayoutRepository,
    private val suggestions: HomeSuggestions,
    private val nextUp: NextUp,
) {
    /** 上一次读时，合成的那一行里哪几部分没读到，见 [mergedRow]。 */
    private var missedBefore = emptySet<Int>()

    /**
     * 读取首页内容，交给 [show]；令牌失效时删掉会话。
     *
     * [shownRows] 是首页上现在的行。[keepFailedRows] 为 true 时，这次没读到的行继续显示原来的内容。
     * 推荐常常比其他行慢：不等它，先显示其他行，读到了再补上；自己加的行只等一小会儿，同样再补上。
     * 首页上已经有这一行时才一起换，免得它消失一下又出来。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun load(
        session: Session,
        shownRows: List<HomeRow>,
        keepFailedRows: Boolean,
        keepSuggestions: Boolean,
        show: (HomeContent) -> Unit,
    ) = coroutineScope {
        val shown = shownRows.associateBy { it.key }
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
            putItemsRow(HomeRowKeys.FAVORITES, RowTitle.Favorites, CardStyle.POSTER, favorites, fallback) { items ->
                AllFavorites.takeIf { items.size >= FAVORITES_LIMIT }
            }
            for ((library, result) in latest) {
                putItemsRow(
                    HomeRowKeys.latest(library.id),
                    RowTitle.Latest(library.name),
                    library.type.latestStyle,
                    result,
                    fallback,
                ) { allRecentlyAdded(library) }
            }
            for ((row, call) in customCalls) if (call.isCompleted) putCustomRow(row, call.getCompleted(), fallback)
            if (suggestionsCall?.isCompleted == true) {
                val suggested = suggestionsCall.getCompleted()
                putItemsRow(HomeRowKeys.SUGGESTIONS, RowTitle.Suggestions, CardStyle.POSTER, suggested, fallback)
            }
        }
        fun rows(built: Map<String, HomeRow>) = layout.order(defaultKeys).mapNotNull { built[it] }

        fun showSoFar() {
            val rows = rows(shown.filterKeys { it == HomeRowKeys.SUGGESTIONS } + built())
            if (rows.isNotEmpty()) show(HomeContent.Rows(rows))
        }

        if (customCalls.any { it.second.isActive } ||
            (!hasSuggestions && suggestionsCall?.isActive == true)
        ) {
            showSoFar()
        }
        // 读到一行补一行：有一行特别慢时不挡着别的
        val late = (customCalls.map { it.second } + listOfNotNull(suggestionsCall)).filter { it.isActive }
        late.map { call -> launch { call.join().also { showSoFar() } } }.joinAll()
        val suggested = suggestionsCall?.await()
        if (suggested?.isExpired == true) {
            sessionRepository.expire(session)
            return@coroutineScope
        }
        val rows = rows(built())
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
        more: (List<MediaItem>) -> CustomHomeRow? = { null },
    ) {
        if (result.failedForNow) fallback[key]?.let { put(key, it) }
        // 同一行里条目重复会让列表崩溃，去重一次
        val items = (result as? ServerResult.Success)?.value?.distinctBy { it.id }.orEmpty()
        if (items.isNotEmpty()) put(key, HomeRow.Items(key, title, style, items, more(items)))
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

    companion object {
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
