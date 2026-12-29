package io.github.gladtbam.koi.core.fonts

/**
 * 字幕指定的字体找不到时，按字体名归成的风格。归不进别的风格的都算 [SANS]。
 *
 * 按子串比较，不区分大小写，和 fontconfig 的 `contains` 一样。一个名字同时像几种风格时按 [of] 里的先后算。
 */
enum class SubtitleFontStyle(
    /** 名字里有这些词就算这种风格。 */
    val keywords: List<String>,
    /** 名字里有这些词就不算，比如 Microsoft Sans Serif 不是衬线字体。 */
    val excludes: List<String> = emptyList(),
) {
    /** 黑体、哥特体和其他。 */
    SANS(emptyList()),

    /** 宋体、明朝体和西文衬线字体。 */
    SERIF(
        listOf(
            "serif",
            // 中文：宋体、仿宋、明体（细明体等）、隶书
            "宋", "明體", "明体", "隶", "隸", "Song", "SimSun", "Ming", "LiSu",
            // 日文：明朝体（ＭＳ 明朝、游明朝、リュウミン等）
            "明朝", "Mincho", "Ryumin", "リュウミン",
            // 韩文：바탕、명조、궁서
            "바탕", "명조", "궁서", "Batang", "Myeongjo", "Gungsuh",
            // 西文衬线字体
            "Times", "Georgia", "Cambria", "Garamond", "Palatino", "Antiqua", "Baskerville", "Bodoni", "Didot",
            "Constantia", "Bookman", "Caslon", "Minion",
        ),
        excludes = listOf("sans"),
    ),

    /** 楷体、日文楷书。 */
    KAI(listOf("楷", "Kai")),

    /** 圆体、日文丸ゴシック。 */
    ROUNDED(listOf("圆", "圓", "Yuan", "Maru", "丸ゴ", "Round")),

    /** 等宽字体。不用 "Sans Mono"，它会匹配到替代用的 Droid Sans Mono。 */
    MONOSPACE(
        listOf(
            "monospace", "Courier", "Consolas", "Lucida Console", "Monaco", "Menlo", "Inconsolata", "Typewriter",
            "DejaVu Sans Mono", "Liberation Mono", "Noto Sans Mono", "Source Code",
        ),
    ),
    ;

    fun matches(fontName: String): Boolean =
        keywords.any { fontName.contains(it, ignoreCase = true) } && excludes.none {
            fontName.contains(it, ignoreCase = true)
        }

    companion object {
        /** 一个名字同时像几种风格时，排在前面的算数。 */
        val PRIORITY = listOf(MONOSPACE, KAI, SERIF, ROUNDED)

        fun of(fontName: String): SubtitleFontStyle = PRIORITY.firstOrNull { it.matches(fontName) } ?: SANS
    }
}

/**
 * 缺字体时用什么替代：[styles] 是每种风格选的替代字体，没选的用默认；[fonts] 给某个字体名单独指定替代字体，
 * 比按风格优先。值是字体名（family），[NOTO_SANS_CJK] 和 [NOTO_SERIF_CJK] 按字幕的字形展开成具体的字体名。
 *
 * 只在字体真的找不到时替代：片子里或设备上有原字体时用原字体。
 */
data class SubstituteRules(
    val styles: Map<SubtitleFontStyle, String> = emptyMap(),
    val fonts: Map<String, String> = emptyMap(),
) {
    /** 给 [fontName] 单独指定的替代字体，字体名不区分大小写。 */
    fun forFont(fontName: String): String? =
        fonts.entries.firstOrNull { it.key.equals(fontName, ignoreCase = true) }?.value

    companion object {
        /** 内置的 Noto Sans CJK，各字形的字体名是 "Noto Sans CJK SC" 等。 */
        const val NOTO_SANS_CJK = "Noto Sans CJK"

        /** Noto Serif CJK，来自宋体字体包或者系统自带。 */
        const val NOTO_SERIF_CJK = "Noto Serif CJK"
    }
}
