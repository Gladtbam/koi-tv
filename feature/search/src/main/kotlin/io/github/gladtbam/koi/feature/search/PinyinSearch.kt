package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.data.text.NameInitials
import io.github.gladtbam.koi.core.data.text.NamePinyin
import io.github.gladtbam.koi.core.data.text.PinyinMatch
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.SearchName
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 名称表里的一项，和它的首字母缩写（大写）、拼音：“冰海战记”是 BHZJ 和“bing hai zhan ji”。 */
data class IndexedName(val id: String, val category: SearchCategory, val abbreviation: String, val pinyin: String = "")

/**
 * 拼音搜索：服务器不支持，Koi 用名称表自己找。可以只打首字母（bhzj），也可以打全拼，不用打完（bingha）。
 *
 * 只在搜索词只有字母和数字、至少两个字、含字母时才找，空格不算。
 * 名称从头就对上的排在前面；搜索词有三个字以上时，从中间的字开始对上的也算，排在后面。
 * 同样对上时首字母的在前，再按名称表的顺序（服务器的名称排序）。
 */
internal object PinyinSearch {

    /** 两个字母在中间碰巧对上太常见，只按开头找。 */
    private const val MIN_CONTAINS_LENGTH = 3

    fun accepts(query: String): Boolean = query.withoutSpaces().let { key ->
        key.length >= 2 && key.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } && key.any { it.isLetter() }
    }

    /** 每一类最多 [limitPerCategory] 个匹配的条目 id，没有匹配的分类不列。 */
    fun match(index: List<IndexedName>, query: String, limitPerCategory: Int): Map<SearchCategory, List<String>> {
        val letters = query.withoutSpaces().uppercase()
        val spelling = letters.lowercase()
        return index
            .mapNotNull { name -> rank(name, letters, spelling)?.let { it to name } }
            .sortedBy { (rank, _) -> rank }
            .groupBy({ (_, name) -> name.category }, { (_, name) -> name.id })
            .mapValues { (_, ids) -> ids.take(limitPerCategory) }
    }

    private fun rank(name: IndexedName, letters: String, spelling: String): Int? {
        if (name.abbreviation.startsWith(letters)) return 0
        val pinyin = PinyinMatch.find(name.pinyin, spelling)
        return when {
            pinyin == PinyinMatch.START -> 1
            letters.length < MIN_CONTAINS_LENGTH -> null
            letters in name.abbreviation -> 2
            pinyin == PinyinMatch.INSIDE -> 3
            else -> null
        }
    }

    private fun String.withoutSpaces() = filterNot { it == ' ' }
}

/** 给名称表算缩写和拼音。几千个名称要查几千次，放到后台线程做；测试里换成直接算的版本。 */
open class PinyinIndexBuilder @Inject constructor() {
    open suspend fun build(names: List<SearchName>): List<IndexedName> =
        withContext(Dispatchers.Default) { index(names) }

    protected fun index(names: List<SearchName>): List<IndexedName> {
        val pinyin = NamePinyin()
        return names.map { IndexedName(it.id, it.category, NameInitials.abbreviationOf(it.name), pinyin.of(it.name)) }
    }
}
