package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * 在一个账号上搜索：各分类同时查询。
 *
 * 搜索词像拼音首字母时（见 [InitialsSearch]），同时用名称表按首字母找，找到的排在服务器结果前面。
 * 名称表第一次用到时才读，之后在这个页面里一直用；读失败时只是没有首字母的结果，下次搜索再读。
 */
internal class AccountSearch(
    private val scope: CoroutineScope,
    private val libraryService: MediaLibraryService,
    private val indexBuilder: InitialsIndexBuilder,
) {
    /** 各账号的名称表，键是会话的 key。放在 [scope] 里读，搜索词变了、这次搜索作废时也不中断。 */
    private val nameIndexes = mutableMapOf<String, Pair<Session, Deferred<List<IndexedName>?>>>()

    /**
     * 名字匹配的演职人员。只是多出来的一行，搜不到、出错时都当作没有；令牌真的失效时，同时搜的各个分类也会报。
     *
     * 只搜当前账号：每台服务器都要多一个请求，而同一位演员哪台上都有，多半只是重复。
     */
    suspend fun people(session: Session, query: String): List<Person> =
        (libraryService.searchPeople(session, query, LIMIT) as? ServerResult.Success)?.value.orEmpty()
            .distinctBy { it.id }

    /** 一个账号的搜索结果。[failure] 是第一个出错的分类的错误，令牌失效时一定是 [ServerError.SESSION_EXPIRED]。 */
    class Found(val rows: List<SearchRow>, val failure: ServerError?)

    suspend fun search(session: Session, query: String): Found = coroutineScope {
        val initials = if (InitialsSearch.accepts(query)) async { initialsMatches(session, query) } else null
        val fromServer = SearchCategory.entries
            .map { category -> category to async { libraryService.search(session, query, category, LIMIT) } }
            .map { (category, call) -> category to call.await() }
        val byInitials = initials?.await().orEmpty()
        val rows = fromServer.mapNotNull { (category, result) ->
            (byInitials[category].orEmpty() + (result as? ServerResult.Success)?.value.orEmpty())
                .distinctBy { it.id }
                .take(LIMIT)
                .takeIf { it.isNotEmpty() }
                ?.let { SearchRow(category, it) }
        }
        val errors = fromServer.mapNotNull { (_, result) -> (result as? ServerResult.Failure)?.error }
        Found(rows, errors.firstOrNull { it == ServerError.SESSION_EXPIRED } ?: errors.firstOrNull())
    }

    /** 按首字母找到的条目，按分类；没有找到或者出错时为空。 */
    private suspend fun initialsMatches(session: Session, query: String): Map<SearchCategory, List<MediaItem>> {
        val index = nameIndex(session) ?: return emptyMap()
        val ids = InitialsSearch.match(index, query, LIMIT)
        if (ids.isEmpty()) return emptyMap()
        val items = (libraryService.itemsByIds(session, ids.values.flatten()) as? ServerResult.Success)?.value
            ?: return emptyMap()
        val byId = items.associateBy { it.id }
        return ids.mapValues { (_, categoryIds) -> categoryIds.mapNotNull(byId::get) }
    }

    private suspend fun nameIndex(session: Session): List<IndexedName>? {
        val loading = nameIndexes[session.key]?.takeIf { it.first == session }?.second
            ?: scope.async {
                when (val result = libraryService.searchNames(session)) {
                    is ServerResult.Success -> indexBuilder.build(result.value)
                    is ServerResult.Failure -> null
                }
            }.also { nameIndexes[session.key] = session to it }
        val index = loading.await()
        // 读失败了，下次搜索再读
        if (index == null && nameIndexes[session.key]?.second === loading) nameIndexes -= session.key
        return index
    }

    companion object {
        /** 每一类最多显示的条数。 */
        const val LIMIT = 24
    }
}
