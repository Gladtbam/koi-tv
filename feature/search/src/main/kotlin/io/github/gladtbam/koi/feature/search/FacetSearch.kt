package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleFacet
import kotlinx.coroutines.CoroutineScope

/**
 * 按名字和拼音找类型、制作公司和标签。服务器没有搜它们的接口，所以把名字都读来，由 Koi 自己找；一般几百个。
 * 三份名单各读各的，没读到的下次搜索时再读；一份读完再读下一份：服务器可能要很久，不能占着连接让别的请求等。
 *
 * [libraryId] 不为 null 时只找这个媒体库里的，[kind] 是它列的是什么；不是电影库或剧集库就没有这些。
 */
internal class FacetSearch(
    scope: CoroutineScope,
    libraryService: MediaLibraryService,
    indexBuilder: PinyinIndexBuilder,
    libraryId: String?,
    private val kind: BrowseKind,
) {
    private val tables = TitleFacet.Kind.entries.map { type ->
        AccountTable(scope) { session ->
            (libraryService.searchFacets(session, type, libraryId, kind) as? ServerResult.Success)
                ?.let { indexBuilder.buildFacets(it.value) }
        }
    }

    /** 打开搜索页时就读，第一次搜的时候多半已经有了。 */
    suspend fun prepare(session: Session) {
        if (kind in KINDS) tables.forEach { it.of(session) }
    }

    suspend fun find(session: Session, query: String): List<TitleFacet> =
        if (searches(query)) match(query, tables.map { it.of(session) }) else emptyList()

    /** 只在已经读到的名单里找。 */
    fun findLoaded(session: Session, query: String): List<TitleFacet> =
        if (searches(query)) match(query, tables.map { it.loaded(session) }) else emptyList()

    private fun searches(query: String) = kind in KINDS && FacetMatch.accepts(query)

    /** 标签常把类型又写一遍，重名的只列前面的。 */
    private fun match(query: String, lists: List<List<IndexedFacet>?>): List<TitleFacet> {
        val all = lists.flatMap { it.orEmpty() }.distinctBy { it.facet.name.lowercase() }
        return FacetMatch.find(all, query, AccountSearch.LIMIT)
    }

    private companion object {
        val KINDS = setOf(BrowseKind.ALL_TITLES, BrowseKind.MOVIES, BrowseKind.TV_SHOWS)
    }
}

/** 一个类型、制作公司或标签，和它的首字母缩写、拼音，见 [IndexedName]。 */
data class IndexedFacet(val facet: TitleFacet, val abbreviation: String, val pinyin: String)

/** 名字和搜索词一样的在最前面，再是开头一样的、中间有的，最后是按拼音对上的；同样对上时类型在前，再是公司和标签。 */
internal object FacetMatch {

    /** 只打了一个字母时几乎什么都对得上，不找。 */
    fun accepts(query: String): Boolean = query.length > 1 || query.any { it.code >= FIRST_NON_LATIN }

    fun find(index: List<IndexedFacet>, query: String, limit: Int): List<TitleFacet> {
        val spelling = PinyinSearch.Spelling.of(query)
        return index
            .mapNotNull { entry -> rank(entry, query, spelling)?.let { it to entry.facet } }
            .sortedBy { (rank, _) -> rank }
            .map { (_, facet) -> facet }
            .take(limit)
    }

    private fun rank(entry: IndexedFacet, query: String, spelling: PinyinSearch.Spelling?): Int? {
        val name = entry.facet.name
        return when {
            name.equals(query, ignoreCase = true) -> 0
            name.startsWith(query, ignoreCase = true) -> 1
            name.contains(query, ignoreCase = true) -> 2
            else -> spelling?.rank(entry.abbreviation, entry.pinyin)?.let { it + BY_NAME_RANKS }
        }
    }

    /** 按名字对上的有几档，按拼音对上的都排在它们后面。 */
    private const val BY_NAME_RANKS = 3

    /** 从这里起不是拉丁字母，一个字就可能是完整的词。 */
    private const val FIRST_NON_LATIN = 0x2E80
}
