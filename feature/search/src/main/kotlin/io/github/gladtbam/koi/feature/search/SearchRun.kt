package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.data.OtherAccounts
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 搜一个词，结果写进 [uiState]，有了一部分就先显示一部分。
 *
 * 一个账号上怎么搜见 [AccountSearch]。有一类失败时只是不显示那一类，全都失败才显示错误；
 * 发现令牌失效就删掉本地会话，应用随之回到登录流程。
 *
 * 还登录了别的服务器时一起搜，结果排在当前账号的下面；出错的不显示，也不影响当前账号。
 * 只搜一个媒体库时 [otherAccounts] 为 null：别的服务器上没有这个库，人物也不属于哪个库，都不搜。
 */
internal class SearchRun(
    private val accounts: AccountSearch,
    private val facets: FacetSearch,
    private val sessionRepository: SessionRepository,
    private val otherAccounts: OtherAccounts?,
    private val uiState: MutableStateFlow<SearchUiState>,
) {
    /**
     * 在后台重新搜一次现在的词，结果卡片上的进度和看过标记跟着更新；搜不到或出错时保留现在的结果。
     * 和 [search] 分开：别的服务器还没搜完时不能打断它。变的是当前账号的观看记录，别的服务器上的、人物和类型不用重新搜。
     */
    suspend fun refresh() {
        val before = uiState.value
        val shown = before.content as? SearchContent.Results ?: return
        val session = sessionRepository.activeSession.first() ?: return
        val found = accounts.search(session, before.query)
        if (found.failure == ServerError.SESSION_EXPIRED) {
            sessionRepository.expire(session)
        } else if (found.rows.isNotEmpty() || found.failure == null) {
            // 搜到的都刚从服务器上删掉了，就一个也没有
            val nothing = found.rows.isEmpty() && shown.people.isEmpty() && shown.facets.isEmpty()
            val content = if (nothing) SearchContent.NoResults else shown.copy(rows = found.rows)
            uiState.update { if (it.query == before.query) it.copy(content = content) else it }
        }
    }

    suspend fun search(query: String) {
        if (query.isEmpty()) {
            uiState.value = SearchUiState()
            return
        }
        uiState.value = SearchUiState(query, SearchContent.Loading)
        val session = sessionRepository.activeSession.first() ?: return
        coroutineScope {
            launch { searchOthers(session, query) }
            val matchingPeople = async { if (otherAccounts == null) emptyList() else accounts.people(session, query) }
            val matchingFacets = async { facets.find(session, query) }
            val found = accounts.search(session, query)
            if (found.failure == ServerError.SESSION_EXPIRED) {
                sessionRepository.expire(session)
                coroutineContext.cancelChildren()
                return@coroutineScope
            }
            // 只是多出来的两行，不为它们一直等。之后再补上会把别的服务器的结果往下推
            withTimeoutOrNull(EXTRAS_WAIT_MS) { joinAll(matchingPeople, matchingFacets) }
            val people = matchingPeople.soFar { emptyList() }
            // 别的都没搜到时，不能名单还没读完就说没有：要找的可能正是一个类型。读完的那几份里有了就不再等
            if (found.rows.isEmpty() && found.failure == null && people.isEmpty()) {
                withTimeoutOrNull(NOTHING_WAIT_MS) {
                    while (!matchingFacets.isCompleted && facets.findLoaded(session, query).isEmpty()) delay(LOOK_MS)
                }
            }
            val extras = matchingFacets.soFar { facets.findLoaded(session, query) }
            val content = when {
                found.rows.isNotEmpty() || people.isNotEmpty() || extras.isNotEmpty() ->
                    SearchContent.Results(found.rows, people, extras)
                found.failure != null -> SearchContent.Error(found.failure)
                else -> SearchContent.NoResults
            }
            uiState.update { it.copy(query = query, content = content) }
        }
    }

    /** 同时搜其他服务器，搜完一台显示一台。 */
    private suspend fun searchOthers(session: Session, query: String) = coroutineScope {
        otherAccounts?.searchable(session)?.collect { other ->
            launch {
                val rows = accounts.search(other, query).rows
                if (rows.isEmpty()) return@launch
                val results = OtherServerResults(other.key, other.server.name, rows)
                // 按服务器名排，不按哪台先回来，每次搜顺序都一样
                uiState.update { state -> state.copy(others = (state.others + results).sortedBy { it.serverName }) }
            }
        }
    }

    /** 找到的；还没找完就不等了，用 [otherwise]。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T> Deferred<List<T>>.soFar(otherwise: () -> List<T>): List<T> =
        if (isCompleted) getCompleted() else otherwise().also { cancel() }

    private companion object {
        /** 别的都搜好了还没搜到演职人员和类型时，再等这么久。平时一两百毫秒就有，第一次找类型要等名单。 */
        const val EXTRAS_WAIT_MS = 1_500L

        /** 什么都没搜到、名单还没读完时，最多再等这么久。 */
        const val NOTHING_WAIT_MS = 15_000L
        const val LOOK_MS = 250L
    }
}
