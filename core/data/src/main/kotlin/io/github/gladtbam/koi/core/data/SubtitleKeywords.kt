package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.fonts.CjkVariant
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import java.text.Normalizer

/**
 * 同一种语言有几条字幕时，优先用标题里有这些词的，比如“简日”“特效”或者字幕组的名字。[words] 排在前面的更优先。
 * 不分大小写、全角半角。
 */
class SubtitleKeywords(val words: List<String> = emptyList()) {
    private val normalized = words.map(::normalize)

    /** [track] 的标题里最靠前的词排第几：越靠前数越大，一个都没有时是 0。 */
    internal fun rank(track: SubtitleTrack): Int {
        val title = normalize(track.title ?: return 0)
        val index = normalized.indexOfFirst { it in title }
        return if (index < 0) 0 else words.size - index
    }

    /**
     * 服务器选了第 [index] 条时改用哪条：语言、简繁、是不是强制字幕都一样的里面，标题更合这些词的；没有时还是它。
     */
    internal fun betterThan(index: Int, version: MediaVersion): Int {
        val chosen = version.subtitleTracks.firstOrNull { it.index == index } ?: return index
        val best = version.subtitleTracks
            .filter { it.isForced == chosen.isForced && it.isSameLanguageAs(chosen) }
            .maxByOrNull(::rank)
        return if (best != null && rank(best) > rank(chosen)) best.index else index
    }

    private fun SubtitleTrack.isSameLanguageAs(other: SubtitleTrack): Boolean {
        val same = if (isChinese()) other.isChinese() else sameLanguage(language, other.language)
        return same && !isOtherScript(cjkVariant(), other.cjkVariant())
    }

    companion object {
        /** 一条最多几个词、一个词最多几个字：设置界面上放得下。 */
        const val MAX_WORDS = 10
        const val MAX_LENGTH = 30

        private val SEPARATORS = Regex("[,，、;；\\n]")

        /** 把用户输入的一行拆成一个个词。空格不算分隔：字幕组的名字里常有空格。 */
        fun parse(text: String): List<String> = text.split(SEPARATORS)
            .map { it.trim().take(MAX_LENGTH).trim() }
            .filter { it.isNotEmpty() }
            .distinctBy(::normalize)
            .take(MAX_WORDS)

        private fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase()
    }
}

/** 一条确定是简体、另一条确定是繁体。有一条说不准时不算。 */
internal fun isOtherScript(one: CjkVariant?, other: CjkVariant?): Boolean {
    fun isTraditional(variant: CjkVariant?) = variant == CjkVariant.TC || variant == CjkVariant.HK
    return (one == CjkVariant.SC && isTraditional(other)) || (other == CjkVariant.SC && isTraditional(one))
}
