package io.github.gladtbam.koi.core.ui

import java.util.Locale

/**
 * 音轨、字幕的标题 [title] 里有没有说是什么语言的：“简日双语”“CHT”“English SDH”有，只写了字幕组名字或音频格式的没有。
 * [language] 是这条轨道的语言在界面上的名字。
 */
internal fun titleNamesLanguage(title: String, language: String): Boolean {
    if (title.contains(language, ignoreCase = true) || CJK_WORDS.any { it in title }) return true
    // 按词比：VCB-Studio、Nekomoe kissaten 里也有这些字母，但不是单独的词
    return WORDS.findAll(title.lowercase(Locale.ROOT)).any { it.value in LANGUAGE_WORDS }
}

private val WORDS = Regex("""\p{L}[\p{L}\p{M}]*\d*""")

/** 中日韩文标题里的说法。单独的“中”“日”常在字幕组的名字里，不算。 */
private val CJK_WORDS = listOf(
    "简", "簡", "繁", "双语", "雙語", "中文", "中字", "中英", "中日", "中配", "英文", "英语", "英語", "英字", "英中", "日文", "日语", "日語",
    "日字", "日中", "日英", "日本語", "国语", "國語", "国配", "國配", "台配", "普通话", "普通話", "粤", "粵", "韩语", "韓語", "韩文", "韓文",
    "한국어",
)

/** 字幕组和压制组常用的缩写，和常见语言的英文名、自称。写死而不是问系统：弱盒子上把所有语言问一遍要很久。 */
private val LANGUAGE_WORDS = (
    "chs cht sc tc gb big5 hans hant zh chi zho cn chinese mandarin cantonese " +
        "jp jpn jap ja japanese kr kor ko korean en eng english " +
        "spanish castellano latino french german italian portuguese brazilian russian ukrainian polish czech slovak " +
        "hungarian romanian bulgarian croatian serbian slovenian greek turkish hebrew arabic persian hindi thai " +
        "vietnamese indonesian malay filipino tagalog dutch swedish norwegian danish finnish icelandic catalan " +
        "español français deutsch italiano português русский українська polski čeština magyar română ελληνικά türkçe " +
        "עברית العربية हिन्दी ไทย việt bahasa nederlands svenska norsk dansk suomi"
    ).split(' ').toSet()
