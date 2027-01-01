package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.data.OtherAccounts
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleFacet
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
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
            val extras = MutableStateFlow(Extras())
            val searching = launch { searchExtras(session, query, extras) }
            val found = accounts.search(session, query)
            if (found.failure == ServerError.SESSION_EXPIRED) {
                sessionRepository.expire(session)
                coroutineContext.cancelChildren()
                return@coroutineScope
            }
            // 只是多出来的两行，不为它们一直等。之后再补上会把别的服务器的结果往下推
            withTimeoutOrNull(EXTRAS_WAIT_MS) { extras.first { it.isDone } }
            // 别的都没搜到时，不能人物还没搜完、名单还没读完就说没有：要找的可能正是一个类型。有一样搜到了就不再等
            if (found.rows.isEmpty() && found.failure == null) {
                withTimeoutOrNull(NOTHING_WAIT_MS) {
                    combine(extras, uiState) { more, state -> more.isEnough || state.others.isNotEmpty() }.first { it }
                }
                // 别的服务器上有了，要等这个账号的搜完才显示，就再等一小会儿
                if (uiState.value.others.isNotEmpty()) {
                    withTimeoutOrNull(OTHERS_WAIT_MS) { extras.first { it.isEnough } }
                }
            }
            searching.cancel()
            val (people, facets) = extras.value
            val content = when {
                found.rows.isNotEmpty() || people.isNotEmpty() || facets.isNotEmpty() ->
                    SearchContent.Results(found.rows, people, facets)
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

    /** 当前账号上的人物和类型，到现在找到的。 */
    private data class Extras(
        val people: List<Person> = emptyList(),
        val facets: List<TitleFacet> = emptyList(),
        val isDone: Boolean = false,
    ) {
        /** 有一样搜到了，或者都搜完了。 */
        val isEnough: Boolean get() = isDone || people.isNotEmpty() || facets.isNotEmpty()
    }

    private suspend fun searchExtras(session: Session, query: String, extras: MutableStateFlow<Extras>) {
        coroutineScope {
            launch { facets.find(session, query).collect { found -> extras.update { it.copy(facets = found) } } }
            if (otherAccounts != null) {
                val people = accounts.people(session, query)
                extras.update { it.copy(people = people) }
            }
        }
        extras.update { it.copy(isDone = true) }
    }

    private companion object {
        /** 别的都搜好了还没搜到演职人员和类型时，再等这么久。平时一两百毫秒就有，第一次找类型要等名单。 */
        const val EXTRAS_WAIT_MS = 1_500L

        /** 什么都没搜到、人物和名单还没好时，最多再等这么久。 */
        const val NOTHING_WAIT_MS = 15_000L

        /** 这时别的服务器上已经搜到了，只再等这么久。 */
        const val OTHERS_WAIT_MS = 3_000L
    }
}
