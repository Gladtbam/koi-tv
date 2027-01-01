package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.model.initialAudio
import io.github.gladtbam.koi.core.model.initialSubtitle
import java.util.Locale
import kotlinx.serialization.Serializable

/**
 * 想用的音轨和字幕：一部剧（或一部电影）上次选的，或者这一集正在用的。
 *
 * 字幕组的片子每集轨道一般一样，但序号、顺序不一定相同，所以不记序号，记语言、标题、格式，
 * 到别的文件里找最像的那条。新加的字段要给默认值，旧版本存下的文件才读得出来。
 */
@Serializable
data class TrackPreference(
    val audio: AudioTrackTraits? = null,
    /** 关掉字幕以后还留着，再打开时好恢复。 */
    val subtitle: SubtitleTrackTraits? = null,
    /** 想关掉字幕。 */
    val subtitlesOff: Boolean = false,
    /** 同时显示的第二条字幕；null 表示只显示一条。 */
    val secondarySubtitle: SubtitleTrackTraits? = null,
) {
    fun withAudio(audio: AudioTrackTraits): TrackPreference = copy(audio = audio)

    /** [subtitle] 为 null 表示关掉字幕。关着时另选一条，以前同时显示的第二条不跟着出来。 */
    fun withSubtitle(subtitle: SubtitleTrackTraits?): TrackPreference = when {
        subtitle == null -> copy(subtitlesOff = true)
        subtitlesOff -> copy(subtitle = subtitle, subtitlesOff = false, secondarySubtitle = null)
        else -> copy(subtitle = subtitle)
    }

    /** 关掉字幕（[off]）或者又打开。[last] 是关掉的那条，不知道或者只有这一集有时为 null，还是原来记的。 */
    fun withSubtitlesOff(off: Boolean, last: SubtitleTrackTraits? = null): TrackPreference =
        copy(subtitle = last ?: subtitle, subtitlesOff = off)

    /** [subtitle] 为 null 表示不要第二条字幕。 */
    fun withSecondarySubtitle(subtitle: SubtitleTrackTraits?): TrackPreference = copy(secondarySubtitle = subtitle)
}

/** 认音轨用的特征。 */
@Serializable
data class AudioTrackTraits(
    val language: String? = null,
    val title: String? = null,
    val codec: String? = null,
    val channels: Int? = null,
)

/** 认字幕用的特征。 */
@Serializable
data class SubtitleTrackTraits(
    val language: String? = null,
    val title: String? = null,
    val codec: String? = null,
    val isForced: Boolean = false,
    val isExternal: Boolean = false,
    val isHearingImpaired: Boolean = false,
)

fun AudioTrack.traits(): AudioTrackTraits = AudioTrackTraits(language, title, codec, channels)

fun SubtitleTrack.traits(): SubtitleTrackTraits =
    SubtitleTrackTraits(language, title, codec, isForced, isExternal, isHearingImpaired)

/** 选音轨、字幕的偏好按什么记：一部剧的所有集共用，电影、单独的视频各记各的。 */
val MediaItem.trackPreferenceGroup: String get() = seriesId ?: part?.filmId ?: id

/** [version] 里该用的音轨；找不到语言相同的就返回 null，交给服务器的默认选择。 */
fun TrackPreference.audioIn(version: MediaVersion): Int? = audio?.closestIn(version.audioTracks)?.index

/**
 * [version] 里该用的字幕。想关掉字幕就返回 [SubtitleChoice.Off]；
 * 找不到语言相同的就返回 [SubtitleChoice.Default]，交给服务器的默认选择。
 */
fun TrackPreference.subtitleIn(version: MediaVersion): SubtitleChoice {
    if (subtitlesOff) return SubtitleChoice.Off
    val match = subtitle?.closestIn(version.subtitleTracks) ?: return SubtitleChoice.Default
    return SubtitleChoice.Track(match.index)
}

sealed interface SubtitleChoice {
    data object Off : SubtitleChoice

    data object Default : SubtitleChoice

    data class Track(val index: Int) : SubtitleChoice
}

/**
 * 选音轨：依次按 [preferences]（为这部剧选过的）、设置里的首选语言 [languages]、服务器的默认选择，
 * 前面的没有或找不到时才看后面的。
 */
fun MediaVersion.preferredAudio(preferences: List<TrackPreference>, languages: LanguagePreference): Int? =
    preferences.firstNotNullOfOrNull { it.audioIn(this) } ?: languages.audioIn(this) ?: initialAudio()

/**
 * 选字幕，null 表示不显示字幕。顺序同 [preferredAudio]；[audioIndex] 是这次要播的音轨，听得懂时可能不用字幕。
 * 首选语言和服务器选的那种语言有几条时，标题里有 [keywords] 的优先；为这部剧选过的不看它。
 */
fun MediaVersion.preferredSubtitle(
    preferences: List<TrackPreference>,
    languages: LanguagePreference,
    audioIndex: Int?,
    keywords: SubtitleKeywords = SubtitleKeywords(),
): Int? {
    val choices = preferences.asSequence().map {
        it.subtitleIn(this)
    } + sequenceOf(languages).map { it.subtitleIn(this, audioIndex, keywords) }
    return when (val choice = choices.firstOrNull { it != SubtitleChoice.Default }) {
        SubtitleChoice.Off -> null
        is SubtitleChoice.Track -> choice.index
        SubtitleChoice.Default, null -> initialSubtitle()?.let { keywords.betterThan(it, this) }
    }
}

/**
 * [version] 里该用的第二条字幕：和记下的最像、又不是第一条 [primary] 的那条。
 * 没有第一条、没记第二条或者找不到时返回 null。
 */
fun TrackPreference.secondarySubtitleIn(version: MediaVersion, primary: Int?): Int? {
    if (primary == null || subtitlesOff) return null
    return secondarySubtitle?.closestIn(version.subtitleTracks.filter { it.index != primary })?.index
}

/** 语言相同的音轨里最像的一条：标题、完整的语言代码、格式、声道数，依次越像越好；一样像时取靠前的。 */
fun AudioTrackTraits.closestIn(candidates: List<AudioTrack>): AudioTrack? = candidates
    .filter { sameLanguage(language, it.language) }
    .maxByOrNull {
        score(sameText(title, it.title), 8) +
            score(sameText(language, it.language), 4) +
            score(sameText(codec, it.codec), 2) +
            score(channels == it.channels, 1)
    }

/**
 * 语言相同的字幕里最像的一条：标题最要紧（字幕组靠它区分简体、繁体、双语），
 * 其次是否只含强制字幕、完整的语言代码、格式，最后是否外挂、是否听障字幕。
 */
fun SubtitleTrackTraits.closestIn(candidates: List<SubtitleTrack>): SubtitleTrack? = candidates
    .filter { sameLanguage(language, it.language) }
    .maxByOrNull {
        score(sameText(title, it.title), 32) +
            score(isForced == it.isForced, 16) +
            score(sameText(language, it.language), 8) +
            score(sameText(codec, it.codec), 4) +
            score(isExternal == it.isExternal, 2) +
            score(isHearingImpaired == it.isHearingImpaired, 1)
    }

internal fun score(matches: Boolean, points: Int) = if (matches) points else 0

private fun sameText(a: String?, b: String?): Boolean =
    a?.trim().orEmpty().equals(b?.trim().orEmpty(), ignoreCase = true)

/** 主语言相同：chi、zho、zh、zh-TW 都算中文；两条都没标语言也算相同。 */
internal fun sameLanguage(a: String?, b: String?): Boolean = languageKey(a) == languageKey(b)

/** 统一成 ISO 639-2 的术语代码。 */
internal fun languageKey(code: String?): String? {
    val primary = code?.trim()?.lowercase(Locale.ROOT)?.split('-', '_')?.first()?.takeIf { it.isNotEmpty() }
        ?: return null
    return when (primary.length) {
        2 -> runCatching { Locale.forLanguageTag(primary).isO3Language }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: primary
        else -> BIBLIOGRAPHIC_TO_TERMINOLOGY[primary] ?: primary
    }
}

/** ISO 639-2 里文献代码和术语代码不同的那些，媒体文件两种都会用。 */
private val BIBLIOGRAPHIC_TO_TERMINOLOGY = mapOf(
    "alb" to "sqi", "arm" to "hye", "baq" to "eus", "bur" to "mya", "chi" to "zho", "cze" to "ces",
    "dut" to "nld", "fre" to "fra", "geo" to "kat", "ger" to "deu", "gre" to "ell", "ice" to "isl",
    "mac" to "mkd", "mao" to "mri", "may" to "msa", "per" to "fas", "rum" to "ron", "slo" to "slk",
    "tib" to "bod", "wel" to "cym",
)
