package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleFacet
import kotlinx.coroutines.CoroutineScope

/**
 * 按名字和拼音找类型、制作公司和标签。服务器没有搜它们的接口，所以第一次搜索时把名字都读来，由 Koi 自己找；
 * 一般几百个。只是多出来的一行，读不到时当作没有。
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
    private val table = AccountTable(scope) { session ->
        (libraryService.searchFacets(session, libraryId, kind) as? ServerResult.Success)
            ?.let { indexBuilder.buildFacets(it.value) }
    }

    suspend fun find(session: Session, query: String): List<TitleFacet> {
        if (kind !in KINDS || !FacetMatch.accepts(query)) return emptyList()
        return FacetMatch.find(table.of(session).orEmpty(), query, AccountSearch.LIMIT)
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
