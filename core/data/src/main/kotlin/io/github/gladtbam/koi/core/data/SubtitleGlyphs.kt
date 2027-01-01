package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.fonts.CjkVariant
import io.github.gladtbam.koi.core.model.SubtitleTrack

/**
 * 字幕该用哪种地区字形：同一个汉字，简体、繁体和日文的标准写法不同。
 * 判断不出来时返回 null，由调用方按系统语言选。
 */
fun SubtitleTrack.cjkVariant(): CjkVariant? = cjkVariantOf(language, title)

/**
 * 先看语言代码里写明的文字或地区（zh-Hans、zh-TW 等，Jellyfin 常从文件名里读出来），
 * 再看标题（简体中文、繁日雙語、CHT、Chinese (Traditional) 等），最后看日文、韩文。
 * 双语字幕（简日、繁日）以中文为准。
 */
internal fun cjkVariantOf(language: String?, title: String?): CjkVariant? {
    val subtags = language?.lowercase()?.replace('_', '-')?.split('-').orEmpty()
    val primary = subtags.firstOrNull()
    if (primary in CHINESE_CODES) chineseVariantOf(subtags.drop(1))?.let { return it }
    when (primary) {
        "chs" -> return CjkVariant.SC
        "cht" -> return CjkVariant.TC
    }
    // 外挂字幕的文件名里有别的标记时（比如 .hi.zh-TW，hi 是听障），服务器会把语言放进标题
    chineseTag(title)?.let { tag -> chineseVariantOf(tag.drop(1))?.let { return it } }
    val titleText = title?.lowercase().orEmpty()
    val titleTokens = titleText.split(NON_LATIN_ALNUM).filterTo(HashSet()) { it.isNotEmpty() }
    chineseVariantOfTitle(titleText, titleTokens)?.let { return it }
    // 流媒体的片源常常只写地区。别的语言的标题里也可能有地名，只在知道是中文时看
    if (primary in CHINESE_CODES) chineseRegionOfTitle(titleText)?.let { return it }
    when (primary) {
        "ja", "jpn" -> return CjkVariant.JP
        "ko", "kor" -> return CjkVariant.KR
    }
    return when {
        JAPANESE_TITLE_WORDS.any { it in titleText } || titleTokens.any { it in JAPANESE_TITLE_TOKENS } -> CjkVariant.JP
        KOREAN_TITLE_WORDS.any { it in titleText } || titleTokens.any { it in KOREAN_TITLE_TOKENS } -> CjkVariant.KR
        else -> null
    }
}

/** [text] 整个就是中文的语言代码（zh、zh-TW、chi 等）时拆成一段段返回，不是时返回 null。 */
private fun chineseTag(text: String?): List<String>? =
    text?.trim()?.lowercase()?.replace('_', '-')?.split('-')?.takeIf { it.first() in CHINESE_CODES }

/** 是不是中文字幕：看语言代码，再看标题里写没写简体、繁体或者中文的语言代码。 */
internal fun SubtitleTrack.isChinese(): Boolean =
    chineseTag(language) != null || chineseTag(title) != null || cjkVariant() in CHINESE_VARIANTS

private val CHINESE_VARIANTS = setOf(CjkVariant.SC, CjkVariant.TC, CjkVariant.HK)

/** 粤语字幕一般用香港繁体。 */
private fun chineseVariantOf(subtags: List<String>): CjkVariant? = when {
    "hk" in subtags -> CjkVariant.HK
    "hant" in subtags || "tw" in subtags || "mo" in subtags -> CjkVariant.TC
    "hans" in subtags || "cn" in subtags || "sg" in subtags -> CjkVariant.SC
    else -> null
}

/** 简繁标记都有（比如简繁双语）时说不准，不判断。 */
private fun chineseVariantOfTitle(text: String, tokens: Set<String>): CjkVariant? {
    val traditional = TRADITIONAL_TITLE_WORDS.any { it in text } || tokens.any { it in TRADITIONAL_TITLE_TOKENS }
    val simplified = SIMPLIFIED_TITLE_WORDS.any { it in text } || tokens.any { it in SIMPLIFIED_TITLE_TOKENS }
    return when {
        traditional && !simplified -> CjkVariant.TC
        simplified && !traditional -> CjkVariant.SC
        else -> null
    }
}

private fun chineseRegionOfTitle(text: String): CjkVariant? = when {
    "hong kong" in text || "香港" in text -> CjkVariant.HK
    "taiwan" in text || "台湾" in text || "臺灣" in text || "台灣" in text -> CjkVariant.TC
    else -> null
}

/** 粤语（yue）也算中文，只是后面不会带 Hans、Hant。 */
private val CHINESE_CODES = setOf("zh", "zho", "chi", "cmn", "yue")

/** 标题里的英文缩写只按完整的词比较，免得字幕组名里碰巧有 sc、tc 也算上。 */
private val NON_LATIN_ALNUM = Regex("[^a-z0-9]+")

// "簡" 是 "简" 的繁体写法，"簡體" 说的还是简体
private val SIMPLIFIED_TITLE_WORDS = listOf("简", "簡")
private val SIMPLIFIED_TITLE_TOKENS = setOf("chs", "sc", "gb", "hans", "simplified")
private val TRADITIONAL_TITLE_WORDS = listOf("繁", "正體", "正体")
private val TRADITIONAL_TITLE_TOKENS = setOf("cht", "tc", "big5", "hant", "traditional")
private val JAPANESE_TITLE_WORDS = listOf("日本語", "日语", "日語", "日文")
private val JAPANESE_TITLE_TOKENS = setOf("jp", "jpn", "japanese")
private val KOREAN_TITLE_WORDS = listOf("한국어", "韩语", "韓語")
private val KOREAN_TITLE_TOKENS = setOf("kor", "korean")
