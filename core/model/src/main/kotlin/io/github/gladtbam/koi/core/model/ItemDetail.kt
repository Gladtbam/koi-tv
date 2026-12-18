package io.github.gladtbam.koi.core.model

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
    /** 剧集完结的年份。 */
    val endYear: Int?,
    /** 剧集是否还在连载。 */
    val continuing: Boolean,
    /** 大幅背景图，16:9。 */
    val backdrop: ItemImage?,
    /** 可以播放的版本，比如同一部电影的 1080p 和 4K；剧集和季没有。 */
    val versions: List<MediaVersion>,
)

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
)
