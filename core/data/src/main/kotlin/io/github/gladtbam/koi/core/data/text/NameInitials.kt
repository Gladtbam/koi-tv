package io.github.gladtbam.koi.core.data.text

import android.icu.text.AlphabeticIndex
import android.icu.util.ULocale

/**
 * 名称的首字母，给字母跳转和拼音首字母搜索用。
 *
 * 拉丁字母取它本身（大写），汉字取拼音首字母，数字、符号、假名等其他文字归到 [OTHER]。
 * 名称开头的空格和符号跳过，比如“【我推的孩子】”按“我”算。
 *
 * 汉字的拼音来自系统自带的 ICU：按简体中文的拼音排序规则把字分到 A–Z 的组里，和通讯录按拼音分组是同一个办法。
 * 多音字按排序规则里的读音，一般是最常用的那个。
 */
object NameInitials {

    /** 数字、符号和其他文字的组。 */
    const val OTHER = '#'

    /** 全部的组，按跳转栏上的顺序：[OTHER] 在最前，然后是 A–Z。 */
    val ALL: List<Char> = listOf(OTHER) + ('A'..'Z')

    /** 建索引要读排序规则，几十毫秒，第一次用到时再建；建好后可以在多个线程里用。 */
    private val index: AlphabeticIndex.ImmutableIndex<Any> by lazy {
        AlphabeticIndex<Any>(ULocale.SIMPLIFIED_CHINESE).buildImmutableIndex()
    }

    /** [name] 的首字母：第一个字母或数字所在的组。没有字母和数字时是 [OTHER]。 */
    fun of(name: String): Char {
        var i = 0
        while (i < name.length) {
            val codePoint = name.codePointAt(i)
            if (Character.isLetterOrDigit(codePoint)) return ofCodePoint(codePoint)
            i += Character.charCount(codePoint)
        }
        return OTHER
    }

    /**
     * [name] 的首字母缩写，给拼音首字母搜索用，全部大写：汉字每个字取拼音首字母，
     * 拉丁字母的词取第一个字母，数字照搬，其余的字（符号、假名、谚文等）跳过。
     * 比如“冰海战记”是 BHZJ，“Code Geass 亡国的阿基德”是 CGWGDAJD，“86-不存在的战区”是 86BCZDZQ。
     */
    fun abbreviationOf(name: String): String = buildString {
        var inLatinWord = false
        var i = 0
        while (i < name.length) {
            val codePoint = name.codePointAt(i)
            i += Character.charCount(codePoint)
            when {
                codePoint in '0'.code..'9'.code -> {
                    append(codePoint.toChar())
                    inLatinWord = false
                }
                Character.isLetter(codePoint) &&
                    Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.LATIN -> {
                    // 一个拉丁字母的词只取第一个字母；带重音的字母（é）也按它的组算
                    if (!inLatinWord) ofCodePoint(codePoint).takeIf { it != OTHER }?.let(::append)
                    inLatinWord = true
                }
                Character.isLetter(codePoint) -> {
                    // 汉字一个字一个字母；假名、谚文等不在 A–Z 的组里，跳过
                    ofCodePoint(codePoint).takeIf { it != OTHER }?.let(::append)
                    inLatinWord = false
                }
                else -> inLatinWord = false
            }
        }
    }

    /** 一个字所在的组。 */
    fun ofCodePoint(codePoint: Int): Char {
        if (codePoint in 'A'.code..'Z'.code) return codePoint.toChar()
        if (codePoint in 'a'.code..'z'.code) return (codePoint - ('a' - 'A')).toChar()
        // 其余的 ASCII 字符是数字和符号，不用查索引
        if (codePoint < 0x80) return OTHER
        val bucket = index.getBucket(index.getBucketIndex(String(Character.toChars(codePoint)))) ?: return OTHER
        // 排在 A 前面和 Z 后面的（数字、假名、谚文等）都在首尾的溢出组里
        if (bucket.labelType != AlphabeticIndex.Bucket.LabelType.NORMAL) return OTHER
        val label = bucket.label.firstOrNull()?.uppercaseChar() ?: return OTHER
        return if (label in 'A'..'Z') label else OTHER
    }
}
