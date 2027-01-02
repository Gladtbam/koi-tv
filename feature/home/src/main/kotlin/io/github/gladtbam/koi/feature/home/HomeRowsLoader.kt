package io.github.gladtbam.koi.feature.home

import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.HomeRowKeys
import io.github.gladtbam.koi.core.data.HomeSuggestions
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.NextUp
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.errorOrNull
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
    private val mergedRow = MergedRow(nextUp)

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

        // 和左侧导航共用一次读取
        val librariesCall = async { mediaLibraries.get(session) }
        val requests = HomeRowRequests(this, session, layout, libraryService, nextUp)
        val suggestionsCall = requests.ifShown(HomeRowKeys.SUGGESTIONS) { suggestions.get(session, keepSuggestions) }
        val customCalls = requests.custom

        val libraries = when (val result = librariesCall.await()) {
            is ServerResult.Success -> result.value
            is ServerResult.Failure -> {
                requests.cancel()
                if (result.error == ServerError.SESSION_EXPIRED) {
                    sessionRepository.expire(session)
                } else {
                    show(HomeContent.Error(result.error))
                }
                return@coroutineScope
            }
        }
        val latestCalls = requests.latest(libraries)
        val resume = requests.resume?.await()
        val following = requests.nextUp?.await()
        val favorites = requests.favorites?.await()
        val latest = latestCalls.map { (library, call) -> library to call.await() }
        // 自己加的行有的很慢（几千部的文件夹按评分排），不能因为它们整页都不显示
        withTimeoutOrNull(CUSTOM_WAIT_MS) { customCalls.forEach { it.second.await() } }
        customCalls.forEach { (row, call) -> if (row.key in shown) call.await() }

        // 自己加的行不算：合集后来不让这个账号看了，有的服务器回的也是“没登录”，不能因此退出账号
        val own = listOfNotNull(resume, following, favorites) + latest.map { it.second }
        if (own.any { it.isExpired }) {
            requests.cancel()
            sessionRepository.expire(session)
            return@coroutineScope
        }
        val defaultKeys = layout.defaultKeys(libraries)
        val merged = layout.mergeNextUp
        val continued = if (merged) {
            mergedRow.of(
                session,
                resume,
                following,
                requests.history?.await(),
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
                AllFavorites.takeIf { items.size >= HomeRowRequests.FAVORITES_LIMIT }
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
        fun rows(built: Map<String, HomeRow>) = layout.order(defaultKeys).mapNotNull { built[it]?.withPictures(layout) }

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
                else -> (own + listOfNotNull(suggested)).firstNotNullOfOrNull { it.errorOrNull }
                    ?.let { HomeContent.Error(it) }
                    ?: HomeContent.NothingToShow
            },
        )
    }

    companion object {
        /** 自己加的行最多比其他行多等这么久。 */
        const val CUSTOM_WAIT_MS = 1_000L
    }
}
