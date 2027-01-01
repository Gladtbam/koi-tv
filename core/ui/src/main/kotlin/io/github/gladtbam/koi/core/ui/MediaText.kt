package io.github.gladtbam.koi.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleTrack
import java.util.Locale

/** 单集编号，比如“第 1 季第 3 集”；特别篇（第 0 季）是“特别篇 3”；一个文件里有两集时是“第 1 季第 3–4 集”；没有集号时为 null。 */
@Composable
@ReadOnlyComposable
fun episodeCode(item: MediaItem): String? {
    val season = item.seasonNumber
    val numbers = item.episodeNumbers ?: return null
    if (season == null || season == 0) return episodeNumberText(item)
    val number = if (numbers.first == numbers.last) "${numbers.first}" else "${numbers.first}–${numbers.last}"
    return stringResource(R.string.ui_episode_code, season, number)
}

/**
 * 季里的集号，比如“第 3 集”。特别篇是“特别篇 3”：服务器把特别篇按播出顺序插进正片季时，
 * 它和正片的集号会重复，要分开写。没有集号时为 null。
 */
@Composable
@ReadOnlyComposable
fun episodeNumberText(item: MediaItem): String? {
    val numbers = item.episodeNumbers ?: return null
    val special = item.seasonNumber == 0
    return if (numbers.first == numbers.last) {
        stringResource(if (special) R.string.ui_special_number else R.string.ui_episode_number, numbers.first)
    } else {
        stringResource(
            if (special) R.string.ui_special_numbers else R.string.ui_episode_numbers,
            numbers.first,
            numbers.last,
        )
    }
}

/** 季名。特别篇（第 0 季）统一叫“特别篇”，服务器给的名字可能是英文的 Specials。 */
@Composable
@ReadOnlyComposable
fun seasonName(season: MediaItem): String =
    if (season.seasonNumber == 0) stringResource(R.string.ui_specials) else season.name

/** 片长，比如“1 小时 58 分钟”“24 分钟”。 */
@Composable
@ReadOnlyComposable
fun durationText(millis: Long): String {
    val totalMinutes = (millis / 60_000).coerceAtLeast(1)
    val hours = (totalMinutes / 60).toInt()
    val minutes = (totalMinutes % 60).toInt()
    return when {
        hours > 0 && minutes > 0 -> stringResource(R.string.ui_duration_hours_minutes, hours, minutes)
        hours > 0 -> stringResource(R.string.ui_duration_hours, hours)
        else -> stringResource(R.string.ui_duration_minutes, minutes)
    }
}

/** 播放位置，比如 12:34、1:02:03。 */
fun positionText(millis: Long): String {
    val totalSeconds = millis / 1000
    val hours = totalSeconds / 3600
    val minutes = totalSeconds % 3600 / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
    }
}

/** 音轨或字幕在列表里的两行文字。只有一行的地方用 [oneLine]。 */
data class TrackText(val headline: String, val supporting: String?, val oneLine: String = headline)

/** 有标题用标题，没有就用语言名；第二行是语言、格式和各种标记。 */
@Composable
fun audioTrackText(track: AudioTrack): TrackText {
    val language = languageName(track.language)
    val default = stringResource(R.string.ui_track_default)
    return TrackText(
        headline = track.title ?: language ?: stringResource(R.string.ui_track_unknown_language),
        oneLine = trackOneLine(track.title, language) ?: stringResource(R.string.ui_track_unknown_language),
        supporting = joinWithDot(
            listOfNotNull(
                language.takeIf { track.title != null },
                audioFormatLabel(track.codec, track.profile),
                channelsLabel(track.channels),
                default.takeIf { track.isDefault },
            ),
        ).ifEmpty { null },
    )
}

@Composable
fun subtitleTrackText(track: SubtitleTrack): TrackText {
    val language = languageName(track.language)
    val default = stringResource(R.string.ui_track_default)
    val forced = stringResource(R.string.ui_track_forced)
    val external = stringResource(R.string.ui_track_external)
    val hearingImpaired = stringResource(R.string.ui_track_hearing_impaired)
    return TrackText(
        headline = track.title ?: language ?: stringResource(R.string.ui_track_unknown_language),
        oneLine = trackOneLine(track.title, language) ?: stringResource(R.string.ui_track_unknown_language),
        supporting = joinWithDot(
            listOfNotNull(
                language.takeIf { track.title != null },
                subtitleFormatLabel(track.codec),
                default.takeIf { track.isDefault },
                forced.takeIf { track.isForced },
                external.takeIf { track.isExternal },
                hearingImpaired.takeIf { track.isHearingImpaired },
            ),
        ).ifEmpty { null },
    )
}

/** 标题里没有说是什么语言的（只写了字幕组、只写了音频格式）时把语言放在前面。都没有时为 null。 */
@Composable
private fun trackOneLine(title: String?, language: String?): String? = when {
    title == null -> language
    language == null || titleNamesLanguage(title, language) -> title
    else -> joinWithDot(listOf(language, title))
}

/** 文件里的语言代码（chi、jpn 等）用界面语言怎么说；没标语言、认不出时为 null。 */
@Composable
@ReadOnlyComposable
fun languageName(code: String?): String? = languageDisplayName(code, LocalConfiguration.current.locales[0])

/** 画质的名字：原画，或者“1080p · 20 Mbps”这样的上限。 */
@Composable
fun streamQualityText(quality: StreamQuality): String {
    val height = quality.maxHeight
    val bitrate = quality.maxBitrate
    if (height == null || bitrate == null) return stringResource(R.string.ui_quality_auto)
    val mbps = bitrate / 1_000_000.0
    val number = if (mbps % 1.0 == 0.0) mbps.toInt().toString() else String.format(Locale.ROOT, "%.1f", mbps)
    return stringResource(R.string.ui_quality_limit, height, number)
}

/** 对白增强的档位。 */
@Composable
@ReadOnlyComposable
fun dialogueBoostText(level: DialogueBoost): String = stringResource(
    when (level) {
        DialogueBoost.OFF -> R.string.ui_dialogue_boost_off
        DialogueBoost.LOW -> R.string.ui_dialogue_boost_low
        DialogueBoost.MEDIUM -> R.string.ui_dialogue_boost_medium
        DialogueBoost.HIGH -> R.string.ui_dialogue_boost_high
    },
)
