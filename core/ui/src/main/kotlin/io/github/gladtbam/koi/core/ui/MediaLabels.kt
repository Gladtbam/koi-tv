package io.github.gladtbam.koi.core.ui

import android.icu.text.LocaleDisplayNames
import android.icu.util.ULocale
import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.VideoStream
import java.util.IllformedLocaleException
import java.util.Locale
import java.util.MissingResourceException

/*
 * 编码、分辨率、声道这类技术标签。它们在各语言里写法都一样，不放进字符串资源。
 */

/** 分辨率档位：按宽度判断，宽银幕（比如 3840×1600）也算 4K。 */
fun resolutionLabel(video: VideoStream): String? {
    val width = video.width ?: 0
    val height = video.height ?: 0
    return when {
        width >= 3200 || height >= 2000 -> "4K"
        width >= 2400 || height >= 1400 -> "1440p"
        width >= 1800 || height >= 1000 -> "1080p"
        width >= 1200 || height >= 700 -> "720p"
        height > 0 -> "${height}p"
        else -> null
    }
}

/** 动态范围标签；SDR 不标。 */
fun dynamicRangeLabel(range: DynamicRange): String? = when (range) {
    DynamicRange.HDR10 -> "HDR10"
    DynamicRange.HDR10_PLUS -> "HDR10+"
    DynamicRange.HLG -> "HLG"
    DynamicRange.DOLBY_VISION, DynamicRange.DOLBY_VISION_SDR -> "DV"
    DynamicRange.DOLBY_VISION_HDR10 -> "DV·HDR10"
    DynamicRange.DOLBY_VISION_HLG -> "DV·HLG"
    DynamicRange.SDR, DynamicRange.UNKNOWN -> null
}

/** 音频格式，写法和播放信息里一致；带 Atmos 的 TrueHD 和 E-AC-3 会标出来，DTS 用服务器给的细分类型（如 DTS-HD MA）。 */
fun audioFormatLabel(codec: String?, profile: String?): String? {
    val c = codec?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
    val base = when {
        c == "dts" || c == "dca" -> profile?.takeIf { it.startsWith("DTS", ignoreCase = true) } ?: "DTS"
        c == "truehd" -> "TrueHD"
        c == "eac3" -> "E-AC-3"
        c == "ac3" -> "AC-3"
        c == "aac" -> "AAC"
        c == "flac" -> "FLAC"
        c == "opus" -> "Opus"
        c == "mp3" -> "MP3"
        c == "vorbis" -> "Vorbis"
        c == "alac" -> "ALAC"
        c.startsWith("pcm") -> "PCM"
        else -> c.uppercase(Locale.ROOT)
    }
    val atmos = profile?.contains("Atmos", ignoreCase = true) == true
    return if (atmos) "$base Atmos" else base
}

/** 声道布局：6 声道写作 5.1，8 声道写作 7.1。 */
fun channelsLabel(channels: Int?): String? = when (channels) {
    null, 0 -> null
    1 -> "1.0"
    2 -> "2.0"
    3 -> "2.1"
    6 -> "5.1"
    7 -> "6.1"
    8 -> "7.1"
    else -> "${channels}ch"
}

/** 字幕格式。FFmpeg 和 Jellyfin 对同一种格式有好几种叫法，这里统一。 */
fun subtitleFormatLabel(codec: String?): String? = when (val c = codec?.lowercase(Locale.ROOT)) {
    null, "" -> null
    "ass" -> "ASS"
    "ssa" -> "SSA"
    "subrip", "srt" -> "SRT"
    "webvtt", "vtt" -> "WebVTT"
    "pgssub", "pgs", "hdmv_pgs_subtitle", "sup" -> "PGS"
    "dvdsub", "dvd_subtitle", "vobsub", "sub" -> "VobSub"
    "dvbsub", "dvb_subtitle" -> "DVB"
    "mov_text", "tx3g" -> "TX3G"
    "smi", "sami" -> "SAMI"
    "ttml" -> "TTML"
    else -> c.uppercase(Locale.ROOT)
}

/** 是不是 ASS/SSA 特效字幕，Koi 会用 libass 渲染它们。 */
fun isStyledSubtitle(codec: String?): Boolean =
    codec.equals("ass", ignoreCase = true) || codec.equals("ssa", ignoreCase = true)

/**
 * 把媒体文件里的语言代码转成 [displayLocale] 下的语言名，比如 jpn → 日语，zh-Hant → 繁体中文，zh-TW → 中文（台湾）。
 * 代码怎么认见 [languageLocale]；认不出的代码原样返回。
 *
 * 名称用系统 ICU 的方言名（和系统设置里的语言列表一样）：zh-Hans 在英文下是 “Simplified Chinese”。
 * `Locale.getDisplayName()` 在 Android 上会给出 “Chinese (Simplified Han)” 这样的写法，不用它。
 */
fun languageDisplayName(code: String?, displayLocale: Locale): String? {
    if (code.isNullOrBlank()) return null
    val locale = languageLocale(code) ?: return code
    return LocaleDisplayNames
        .getInstance(ULocale.forLocale(displayLocale), LocaleDisplayNames.DialectHandling.DIALECT_NAMES)
        .localeDisplayName(locale)
}

/**
 * 把媒体文件里的语言代码转成 [Locale]，只留语言、文字（4 个字母）和地区（2 个字母或 3 个数字），其他子标签不管。
 *
 * Jellyfin 用 ISO 639-2，其中有一批 B 类代码（chi、ger、fre 等）和 Java 认识的 T 类代码不同，单独对照。
 * 外挂字幕的语言来自文件名，常带文字或地区（zh-Hant、zh-TW、pt-BR）。认不出的语言返回 null。
 */
internal fun languageLocale(code: String): Locale? {
    val subtags = code.trim().lowercase(Locale.ROOT).split('-', '_')
    val primary = subtags.first()
    val twoLetter = when (primary.length) {
        2 -> primary
        3 -> BIBLIOGRAPHIC_CODES[primary] ?: TERMINOLOGY_CODES[primary]
        else -> null
    } ?: return null
    val language = Locale.forLanguageTag(twoLetter)
    // 系统不认识的两字母代码，语言名就是代码本身
    val name = language.getDisplayLanguage(Locale.ENGLISH)
    if (name.isBlank() || name == twoLetter) return null
    val script = subtags.drop(1).firstOrNull { it.length == 4 && it.all(Char::isLetter) }
    val region = subtags.drop(1).firstOrNull {
        (it.length == 2 && it.all(Char::isLetter)) || (it.length == 3 && it.all(Char::isDigit))
    }
    return try {
        Locale.Builder().setLocale(language).setScript(script).setRegion(region).build()
    } catch (_: IllformedLocaleException) {
        language
    }
}

/** ISO 639-2 的 B 类代码，对应的两字母代码。 */
private val BIBLIOGRAPHIC_CODES = mapOf(
    "chi" to "zh", "ger" to "de", "fre" to "fr", "dut" to "nl", "cze" to "cs", "gre" to "el",
    "per" to "fa", "rum" to "ro", "slo" to "sk", "wel" to "cy", "alb" to "sq", "arm" to "hy",
    "baq" to "eu", "bur" to "my", "geo" to "ka", "ice" to "is", "mac" to "mk", "mao" to "mi",
    "may" to "ms", "tib" to "bo",
)

/** ISO 639-2 的 T 类代码（jpn、zho、eng 等），由系统的语言表生成。 */
private val TERMINOLOGY_CODES: Map<String, String> by lazy {
    Locale.getISOLanguages().mapNotNull { twoLetter ->
        val threeLetter = try {
            Locale.forLanguageTag(twoLetter).isO3Language
        } catch (_: MissingResourceException) {
            null
        }
        threeLetter?.takeIf { it.isNotEmpty() }?.let { it to twoLetter }
    }.toMap()
}

/** 视频编码的常用写法。 */
fun videoFormatLabel(codec: String?): String? = when (val c = codec?.lowercase(Locale.ROOT)) {
    null, "" -> null
    "h264", "avc" -> "H.264"
    "hevc", "h265" -> "HEVC"
    "av1" -> "AV1"
    "vp8", "vp9" -> c.uppercase(Locale.ROOT)
    "mpeg2video" -> "MPEG-2"
    "mpeg4", "msmpeg4v3" -> "MPEG-4"
    "vc1" -> "VC-1"
    else -> c.uppercase(Locale.ROOT)
}
