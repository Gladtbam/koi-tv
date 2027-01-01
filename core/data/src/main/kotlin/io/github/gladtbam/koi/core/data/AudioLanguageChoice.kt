package io.github.gladtbam.koi.core.data

/** 筛选里可以选的一种音轨语言。文件里同一种语言有几种写法（chi、zho、zh），选的时候一起算，都在 [codes] 里。 */
data class AudioLanguageChoice(val codes: Set<String>) {
    /** 给这种语言起名字用的。 */
    val code: String get() = codes.first()

    /** [selected] 是以前选的：那以后服务器上可能多了别的写法。 */
    fun matches(selected: Set<String>): Boolean = codes.any { it in selected }

    companion object {
        /** 服务器列出的 [codes] 合成一种种语言：界面语言（[interfaceLanguage]）的在最前面，接着是常用的，其余照服务器的顺序。 */
        fun of(codes: List<String>, interfaceLanguage: String?): List<AudioLanguageChoice> {
            val common =
                (LanguagePreference.spokenIn(interfaceLanguage) + LanguagePreference.AUDIO_LANGUAGES).distinct()
            return codes.groupBy(::languageKey).values
                .map { AudioLanguageChoice(it.toSet()) }
                .sortedBy { choice ->
                    common.indexOfFirst { sameLanguage(it, choice.code) }.takeIf { it >= 0 } ?: Int.MAX_VALUE
                }
        }
    }
}
