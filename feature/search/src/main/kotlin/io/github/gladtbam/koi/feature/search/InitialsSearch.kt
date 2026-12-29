package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.data.text.NameInitials
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.SearchName
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 名称表里的一项和它的首字母缩写（大写），比如“冰海战记”是 BHZJ。 */
data class IndexedName(val id: String, val category: SearchCategory, val abbreviation: String)

/**
 * 拼音首字母搜索：服务器不支持，Koi 用名称表自己找。
 *
 * 只在搜索词只有字母和数字、至少两个字、含字母时才找，比如 bhzj、hy2。
 * 缩写以搜索词开头的排在前面；搜索词有三个字以上时，缩写中间含有它的也算，排在后面。
 * 同一类里按名称表的顺序（服务器的名称排序）。
 */
internal object InitialsSearch {

    /** 两个字母的缩写在中间出现太常见，只按开头找。 */
    private const val MIN_CONTAINS_LENGTH = 3

    fun accepts(query: String): Boolean =
        query.length >= 2 && query.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } &&
            query.any { it.isLetter() }

    /** 每一类最多 [limitPerCategory] 个匹配的条目 id，没有匹配的分类不列。 */
    fun match(index: List<IndexedName>, query: String, limitPerCategory: Int): Map<SearchCategory, List<String>> {
        val key = query.uppercase()
        val prefix = index.filter { it.abbreviation.startsWith(key) }
        val contains = if (key.length >= MIN_CONTAINS_LENGTH) {
            index.filter { !it.abbreviation.startsWith(key) && it.abbreviation.contains(key) }
        } else {
            emptyList()
        }
        return (prefix + contains)
            .groupBy { it.category }
            .mapValues { (_, names) -> names.take(limitPerCategory).map { it.id } }
    }
}

/** 给名称表算缩写。几千个名称要查几千次拼音，放到后台线程做；测试里换成直接算的版本。 */
open class InitialsIndexBuilder @Inject constructor() {
    open suspend fun build(names: List<SearchName>): List<IndexedName> = withContext(Dispatchers.Default) {
        names.map { IndexedName(it.id, it.category, NameInitials.abbreviationOf(it.name)) }
    }
}
