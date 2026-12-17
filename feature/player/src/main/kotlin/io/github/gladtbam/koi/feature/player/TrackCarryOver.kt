package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import java.util.Locale

/**
 * 这一集最后用的音轨和字幕，自动播放下一集时照着选。
 *
 * 字幕组的片子每集轨道一般一样，但序号、顺序不一定相同，所以不按序号找，按语言、标题、格式找最像的那条。
 */
internal data class TrackPreference(
    val audio: AudioTrack?,
    val subtitle: SubtitleTrack?,
    /** 这一集有字幕，但没有显示。 */
    val subtitlesOff: Boolean,
)

/** 下一集 [version] 里该用的音轨；找不到语言相同的就用服务器的默认选择。 */
internal fun TrackPreference.audioIn(version: MediaVersion): Int? = audio?.closestIn(version.audioTracks)?.index

/**
 * 下一集 [version] 里该用的字幕。这一集关着字幕，下一集也关（返回 [SubtitleChoice.Off]）；
 * 找不到语言相同的就用服务器的默认选择（返回 [SubtitleChoice.Default]）。
 */
internal fun TrackPreference.subtitleIn(version: MediaVersion): SubtitleChoice {
    if (subtitlesOff) return SubtitleChoice.Off
    val match = subtitle?.closestIn(version.subtitleTracks) ?: return SubtitleChoice.Default
    return SubtitleChoice.Track(match.index)
}

internal sealed interface SubtitleChoice {
    data object Off : SubtitleChoice

    data object Default : SubtitleChoice

    data class Track(val index: Int) : SubtitleChoice
}

/** 语言相同的音轨里最像的一条：标题、完整的语言代码、格式、声道数，依次越像越好；一样像时取靠前的。 */
internal fun AudioTrack.closestIn(candidates: List<AudioTrack>): AudioTrack? =
    candidates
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
internal fun SubtitleTrack.closestIn(candidates: List<SubtitleTrack>): SubtitleTrack? =
    candidates
        .filter { sameLanguage(language, it.language) }
        .maxByOrNull {
            score(sameText(title, it.title), 32) +
                score(isForced == it.isForced, 16) +
                score(sameText(language, it.language), 8) +
                score(sameText(codec, it.codec), 4) +
                score(isExternal == it.isExternal, 2) +
                score(isHearingImpaired == it.isHearingImpaired, 1)
        }

private fun score(matches: Boolean, points: Int) = if (matches) points else 0

private fun sameText(a: String?, b: String?): Boolean =
    a?.trim().orEmpty().equals(b?.trim().orEmpty(), ignoreCase = true)

/** 主语言相同：chi、zho、zh、zh-TW 都算中文；两条都没标语言也算相同。 */
private fun sameLanguage(a: String?, b: String?): Boolean = languageKey(a) == languageKey(b)

/** 统一成 ISO 639-2 的术语代码。 */
private fun languageKey(code: String?): String? {
    val primary = code?.trim()?.lowercase(Locale.ROOT)?.split('-', '_')?.first()?.takeIf { it.isNotEmpty() }
        ?: return null
    return when (primary.length) {
        2 -> runCatching { Locale.forLanguageTag(primary).isO3Language }.getOrNull()?.takeIf { it.isNotEmpty() } ?: primary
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
