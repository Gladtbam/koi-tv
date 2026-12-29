package io.github.gladtbam.koi.core.model

import java.time.Instant
import java.time.LocalDate

/** 详情页需要的完整信息。 */
data class ItemDetail(
    val item: MediaItem,
    /** 原名，和名称相同时为 null。 */
    val originalTitle: String?,
    val overview: String?,
    val genres: List<String>,
    /** 分级，比如 PG-13。 */
    val officialRating: String?,
    /** 社区评分，0 到 10。 */
    val communityRating: Float?,
    /** 影评人评分，0 到 100（烂番茄的新鲜度）；大多只有电影有。 */
    val criticRating: Float? = null,
    /** 首播或上映的日期，用 [toCalendarDate] 从服务器记的时刻还原。 */
    val premiereDate: LocalDate? = null,
    /** 剧集完结的年份。 */
    val endYear: Int?,
    /** 剧集是否还在连载。 */
    val continuing: Boolean,
    /** 大幅背景图，16:9。 */
    val backdrop: ItemImage?,
    /** 可以播放的版本，比如同一部电影的 1080p 和 4K；剧集和季没有。 */
    val versions: List<MediaVersion>,
    /** 章节，按开始时间排好。没有章节，或者只有一个从头开始的章节时为空。 */
    val chapters: List<Chapter> = emptyList(),
    /** 演职人员，每人一项，按服务器给的顺序（一般演员在前）。单集常常没有。 */
    val people: List<CastMember> = emptyList(),
    /**
     * 服务器标出的片头、片尾等片段，和详情一起读到时才有（Emby 标在章节里）；
     * null 表示要另外问 [PlaybackService.mediaSegments]。
     */
    val segments: List<MediaSegment>? = null,
    /** 类型、制作公司和标签，点了列出同类。 */
    val facets: List<TitleFacet> = emptyList(),
    /** 分成几个文件（CD1、CD2……），见 [FilmParts]；一般是 1。 */
    val partCount: Int = 1,
    /** 上次开始播放的时刻，按服务器的时钟；没播放过时为 null。 */
    val lastPlayed: Instant? = null,
    /** 这个账号可以从服务器删除它，见 [MediaLibraryService.deleteItem]。 */
    val canDelete: Boolean = false,
)

/** 一个章节。[name] 常常只是“Chapter 01”这样的编号。[image] 是服务器截的章节开头画面，没截时为 null。 */
data class Chapter(val startMillis: Long, val name: String?, val image: ItemImage? = null)

/**
 * 服务器生成的拖动预览缩略图（Jellyfin 叫 Trickplay）。缩略图每隔 [intervalMillis] 取一张，
 * 按行拼成 [tileWidth] × [tileHeight] 张一组的大图，一张大图是一个 tile。
 */
data class TrickplayInfo(
    /** 每张缩略图的像素宽高。 */
    val width: Int,
    val height: Int,
    val tileWidth: Int,
    val tileHeight: Int,
    val thumbnailCount: Int,
    val intervalMillis: Int,
) {
    val thumbnailsPerTile: Int get() = tileWidth * tileHeight
}

/** 一个可以播放的版本，对应服务器上的一个文件。 */
data class MediaVersion(
    val id: String,
    val name: String,
    val container: String?,
    val sizeBytes: Long?,
    val bitrate: Int?,
    val video: VideoStream?,
    val audioTracks: List<AudioTrack>,
    val subtitleTracks: List<SubtitleTrack>,
    /** 服务器按用户的语言偏好选的默认音轨序号。 */
    val defaultAudioIndex: Int?,
    /** 服务器按用户的字幕设置选的默认字幕序号；null 表示默认不开字幕。 */
    val defaultSubtitleIndex: Int?,
    /** 文件里的附件，MKV 常带着 ASS 字幕要用的字体。 */
    val attachments: List<MediaAttachment> = emptyList(),
    /** 这个版本的拖动预览缩略图，每种宽度一份；服务器没生成时为空。null 表示要另外问 [PlaybackService.trickplay]。 */
    val trickplay: List<TrickplayInfo>? = emptyList(),
)

/** 文件里的附件。[index] 是附件自己的序号，取附件时用。 */
data class MediaAttachment(
    val index: Int,
    val fileName: String?,
    val mimeType: String?,
) {
    /** 是不是字体。MKV 里的字体有好几种 MIME 类型的写法，没写时看扩展名。 */
    val isFont: Boolean
        get() {
            val mime = mimeType.orEmpty().lowercase()
            val name = fileName.orEmpty().lowercase()
            return "font" in mime || "truetype" in mime || "opentype" in mime ||
                FONT_EXTENSIONS.any { name.endsWith(it) }
        }

    private companion object {
        val FONT_EXTENSIONS = listOf(".ttf", ".otf", ".ttc", ".otc")
    }
}

data class VideoStream(
    val codec: String?,
    val profile: String?,
    val width: Int?,
    val height: Int?,
    val bitDepth: Int?,
    val frameRate: Float?,
    val dynamicRange: DynamicRange,
    /** 隔行扫描。Koi 的软解不反交错，这种片子设备解不了时交给服务器转码。 */
    val interlaced: Boolean = false,
)

/** 视频的动态范围。杜比视界带兼容层时记下兼容层，播放不了杜比视界的设备可以退回兼容层。 */
enum class DynamicRange {
    SDR,
    HDR10,
    HDR10_PLUS,
    HLG,
    DOLBY_VISION,
    DOLBY_VISION_HDR10,
    DOLBY_VISION_HLG,
    DOLBY_VISION_SDR,
    UNKNOWN,
}

/** 默认音轨：服务器按用户语言偏好选的那条，没有就用文件里标为默认的，再没有就第一条。 */
fun MediaVersion.initialAudio(): Int? =
    defaultAudioIndex?.takeIf { index -> audioTracks.any { it.index == index } }
        ?: audioTracks.firstOrNull { it.isDefault }?.index
        ?: audioTracks.firstOrNull()?.index

/** 默认字幕：服务器按用户字幕设置选的那条；服务器说不开就不开。 */
fun MediaVersion.initialSubtitle(): Int? =
    defaultSubtitleIndex?.takeIf { index -> subtitleTracks.any { it.index == index } }

/** 音轨。[index] 是文件里所有流的统一序号，播放时用它指定音轨。 */
data class AudioTrack(
    val index: Int,
    val codec: String?,
    val profile: String?,
    /** ISO 639-2 语言代码，比如 jpn、chi。 */
    val language: String?,
    val title: String?,
    val channels: Int?,
    val isDefault: Boolean,
    /** 外挂的音轨文件。直接播放原文件时听不到，要由服务器合进转码的流里。 */
    val isExternal: Boolean = false,
)

/** 字幕轨。[index] 是文件里所有流的统一序号，外挂字幕也有序号。 */
data class SubtitleTrack(
    val index: Int,
    val codec: String?,
    /** ISO 639-2 语言代码，比如 chi、jpn。 */
    val language: String?,
    val title: String?,
    val isDefault: Boolean,
    val isForced: Boolean,
    val isExternal: Boolean,
    val isHearingImpaired: Boolean,
    /** 外挂字幕在服务器上的文件名；内封的、服务器没给时为 null。 */
    val fileName: String? = null,
)

/** 服务器给的文件路径 [path] 里的文件名，Windows 和 Linux 的写法都认。 */
fun fileNameIn(path: String?): String? = path?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotEmpty() }
