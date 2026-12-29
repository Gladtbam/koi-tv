package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.fonts.CjkVariant
import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import kotlinx.serialization.Serializable

/**
 * 设置里选的首选语言，用在没有单独为这部剧（或电影）选过音轨、字幕的时候。
 * 语言用 BCP 47 写法，可选的见 [AUDIO_LANGUAGES] 和 [SUBTITLE_LANGUAGES]。
 */
@Serializable
data class LanguagePreference(
    /** 首选的音轨语言；null 时听服务器的。 */
    val audio: String? = null,
    /** 首选的字幕语言，[SUBTITLES_OFF] 是不显示字幕；null 时听服务器的。 */
    val subtitle: String? = null,
    /** 片子里没有首选语言的字幕时不显示字幕；false 时听服务器的。 */
    val hideOtherSubtitles: Boolean = false,
    /** 听得懂的语言，从 [AUDIO_LANGUAGES] 里选：音轨是这些语言时只显示强制字幕。空的时候不看音轨。 */
    val understood: Set<String> = emptySet(),
) {
    /** 选上或去掉一种听得懂的语言。 */
    fun withUnderstood(language: String, selected: Boolean): LanguagePreference =
        copy(understood = if (selected) understood + language else understood - language)

    companion object {
        const val SUBTITLES_OFF = "off"

        private const val SIMPLIFIED = "zh-Hans"
        private const val TRADITIONAL = "zh-Hant"
        private const val CHINESE = "zh"
        private const val CANTONESE = "yue"

        private val OTHERS = listOf("fr", "de", "es", "pt", "it", "ru", "th", "vi")
        val AUDIO_LANGUAGES = listOf("ja", CHINESE, CANTONESE, "en", "ko") + OTHERS
        val SUBTITLE_LANGUAGES = listOf(SIMPLIFIED, TRADITIONAL, "ja", "en", "ko") + OTHERS

        private val COMMENTARY = Regex("commentary|评论|評論|解说|解說|コメンタリ", RegexOption.IGNORE_CASE)
        private val CANTONESE_TITLE = Regex("粤|粵|cantonese", RegexOption.IGNORE_CASE)
    }

    /** [version] 里该用的音轨；没设首选语言，或者没有这种语言时返回 null。 */
    fun audioIn(version: MediaVersion): Int? {
        val wanted = audio ?: return null
        return version.audioTracks
            .filter { it.isIn(wanted) }
            .maxByOrNull {
                // 外挂音轨要请服务器合进来，有内嵌的就用内嵌的
                score(!it.isCommentary, 4) + score(!it.isExternal, 2) + score(it.isDefault, 1)
            }
            ?.index
    }

    /**
     * [version] 播 [audioIndex] 这条音轨时该用的字幕；返回 [SubtitleChoice.Default] 时听服务器的。
     * 首选语言的有几条时，标题里有 [keywords] 的优先。
     */
    fun subtitleIn(
        version: MediaVersion,
        audioIndex: Int?,
        keywords: SubtitleKeywords = SubtitleKeywords(),
    ): SubtitleChoice {
        if (subtitle == SUBTITLES_OFF) return SubtitleChoice.Off
        val audio = version.audioTracks.firstOrNull { it.index == audioIndex }
        if (audio != null && understood.any { audio.isIn(it) }) return forcedSubtitleIn(version, audio, keywords)
        val wanted = subtitle ?: return SubtitleChoice.Default
        val match = version.subtitleTracks
            .filter { it.isIn(wanted) }
            // 只有强制字幕（翻译外语对白和招牌）的那条放最后
            .maxWithOrNull(compareBy<SubtitleTrack> { !it.isForced }.then(closest(wanted, keywords)))
        return when {
            match != null -> SubtitleChoice.Track(match.index)
            hideOtherSubtitles -> SubtitleChoice.Off
            else -> SubtitleChoice.Default
        }
    }

    /**
     * 听得懂 [audio] 时用的字幕：只翻译外语对白和招牌的强制字幕，没有就不显示。
     * 语言按首选的字幕语言，没设时和音轨一样，这种强制字幕是给听得懂音轨的人看的。
     */
    private fun forcedSubtitleIn(
        version: MediaVersion,
        audio: AudioTrack,
        keywords: SubtitleKeywords,
    ): SubtitleChoice {
        val match = version.subtitleTracks
            .filter { it.isForced && (if (subtitle != null) it.isIn(subtitle) else it.isSameLanguageAs(audio)) }
            .maxWithOrNull(closest(subtitle, keywords))
        return match?.let { SubtitleChoice.Track(it.index) } ?: SubtitleChoice.Off
    }

    /** 都是 [wanted] 语言的字幕哪条更合适：简繁写反了的放最后，再看关键词，再看简繁写明了没有。 */
    private fun closest(wanted: String?, keywords: SubtitleKeywords): Comparator<SubtitleTrack> =
        compareBy<SubtitleTrack>(
            { !isOtherScript(it.cjkVariant(), scriptOf(wanted)) },
            { keywords.rank(it) },
            { scriptOf(wanted) != null && it.cjkVariant() != null },
            { !it.isHearingImpaired },
            { it.isDefault },
        )

    /** 粤语音轨配的也是中文字幕。 */
    private fun SubtitleTrack.isSameLanguageAs(audio: AudioTrack): Boolean =
        if (audio.isIn(CHINESE) || audio.isIn(CANTONESE)) isChinese() else sameLanguage(language, audio.language)

    /** 港片的国语、粤语音轨常常都标成中文，靠标题分。 */
    private fun AudioTrack.isIn(wanted: String): Boolean {
        val cantonese = sameLanguage(language, CANTONESE) ||
            (sameLanguage(language, CHINESE) && title?.let(CANTONESE_TITLE::containsMatchIn) == true)
        return when (wanted) {
            CANTONESE -> cantonese
            CHINESE -> !cantonese && sameLanguage(language, CHINESE)
            else -> sameLanguage(language, wanted)
        }
    }

    private val AudioTrack.isCommentary: Boolean get() = title?.let(COMMENTARY::containsMatchIn) == true

    private fun SubtitleTrack.isIn(wanted: String): Boolean = when (wanted) {
        SIMPLIFIED, TRADITIONAL -> isChinese()
        else -> sameLanguage(language, wanted)
    }

    private fun scriptOf(language: String?): CjkVariant? = when (language) {
        SIMPLIFIED -> CjkVariant.SC
        TRADITIONAL -> CjkVariant.TC
        else -> null
    }
}
