package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.map

/**
 * 在一个账号上搜索：各分类同时查询。
 *
 * 搜索词像拼音时（见 [PinyinSearch]），同时用名称表按拼音找，找到的排在服务器结果前面。
 * 名称表第一次用到时才读，之后在这个页面里一直用；读失败时只是没有拼音的结果，下次搜索再读。
 *
 * [libraryId] 不为 null 时只搜这个媒体库。
 */
internal class AccountSearch(
    scope: CoroutineScope,
    private val libraryService: MediaLibraryService,
    private val indexBuilder: PinyinIndexBuilder,
    private val libraryId: String? = null,
) {
    private val names = AccountTable(scope) { session ->
        (libraryService.searchNames(session, libraryId) as? ServerResult.Success)?.let { indexBuilder.build(it.value) }
    }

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
        val pinyin = if (PinyinSearch.accepts(query)) async { pinyinMatches(session, query) } else null
        val fromServer = SearchCategory.entries
            .map { category -> category to async { libraryService.search(session, query, category, LIMIT, libraryId) } }
            .map { (category, call) -> category to call.await() }
        val byPinyin = pinyin?.await().orEmpty()
        val rows = fromServer.mapNotNull { (category, result) ->
            (byPinyin[category].orEmpty() + (result as? ServerResult.Success)?.value.orEmpty())
                .distinctBy { it.id }
                .take(LIMIT)
                .takeIf { it.isNotEmpty() }
                ?.let { SearchRow(category, it) }
        }
        val errors = fromServer.mapNotNull { (_, result) -> (result as? ServerResult.Failure)?.error }
        Found(rows, errors.firstOrNull { it == ServerError.SESSION_EXPIRED } ?: errors.firstOrNull())
    }

    /** 按拼音找到的条目，按分类；没有找到或者出错时为空。 */
    private suspend fun pinyinMatches(session: Session, query: String): Map<SearchCategory, List<MediaItem>> {
        val index = names.of(session) ?: return emptyMap()
        val ids = PinyinSearch.match(index, query, LIMIT)
        if (ids.isEmpty()) return emptyMap()
        val items = (libraryService.itemsByIds(session, ids.values.flatten()) as? ServerResult.Success)?.value
            ?: return emptyMap()
        val byId = items.associateBy { it.id }
        return ids.mapValues { (_, categoryIds) -> categoryIds.mapNotNull(byId::get) }
    }

    companion object {
        /** 每一类最多显示的条数。 */
        const val LIMIT = 24
    }
}
