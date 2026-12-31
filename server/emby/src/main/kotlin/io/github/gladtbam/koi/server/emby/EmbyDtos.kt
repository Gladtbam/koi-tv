package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.server.common.countFacets
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.json.JsonPrimitive

/*
 * Emby 接口的数据，只写 Koi 用到的字段。字段名在 JSON 里是首字母大写（PascalCase），由 [EmbyJson] 统一换算。
 * Emby 的枚举都按字符串收，服务器加了新值也不会解析失败。
 */

/** Emby 接口的 JSON 格式：字段名首字母大写，不认识的字段忽略，null 字段不发送。 */
@OptIn(ExperimentalSerializationApi::class)
internal val EmbyJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    namingStrategy = JsonNamingStrategy { _, _, name -> name.replaceFirstChar { it.uppercaseChar() } }
}

/** `/System/Info/Public`。Jellyfin 的这个接口多一个 ProductName（“Jellyfin Server”），Emby 没有。 */
@Serializable
internal data class PublicSystemInfoDto(
    val id: String? = null,
    val serverName: String? = null,
    val version: String? = null,
    val productName: String? = null,
)

@Serializable
internal data class AuthenticateByNameDto(val username: String, val pw: String)

@Serializable
internal data class AuthenticationResultDto(
    val user: UserDto? = null,
    val accessToken: String? = null,
    val serverId: String? = null,
)

@Serializable
internal data class UserDto(
    val id: String? = null,
    val name: String? = null,
    val policy: UserPolicyDto? = null,
    val primaryImageTag: String? = null,
)

/** 只取用到的权限；转码几项没写的当作允许，真不允许时服务器会拒绝。管理字幕没写的当作没有，不显示入口。 */
@Serializable
internal data class UserPolicyDto(
    val enablePlaybackRemuxing: Boolean = true,
    val enableVideoPlaybackTranscoding: Boolean = true,
    val enableAudioPlaybackTranscoding: Boolean = true,
    val isAdministrator: Boolean = false,
    val enableSubtitleManagement: Boolean = false,
)

/** 没有 Policy 时当作都允许。 */
internal fun UserPolicyDto?.toPlaybackPermissions(): PlaybackPermissions = this?.let {
    PlaybackPermissions(
        remux = it.enablePlaybackRemuxing,
        videoTranscoding = it.enableVideoPlaybackTranscoding,
        audioTranscoding = it.enableAudioPlaybackTranscoding,
        remoteSubtitles = it.isAdministrator || it.enableSubtitleManagement,
    )
} ?: PlaybackPermissions.ALL

/** 字幕网站上搜到的一条字幕（Emby 的 RemoteSubtitleInfo）。 */
@Serializable
internal data class RemoteSubtitleInfoDto(
    val id: String? = null,
    val name: String? = null,
    val providerName: String? = null,
    val format: String? = null,
    val threeLetterISOLanguageName: String? = null,
    val author: String? = null,
    val comment: String? = null,
    val communityRating: Float? = null,
    val downloadCount: Int? = null,
    val isHashMatch: Boolean = false,
    val isForced: Boolean = false,
    val isHearingImpaired: Boolean = false,
)

/** 没有编号的下载不了，跳过。 */
internal fun RemoteSubtitleInfoDto.toRemoteSubtitle(): RemoteSubtitle? {
    val id = id?.takeIf { it.isNotBlank() } ?: return null
    return RemoteSubtitle(
        id = id,
        name = name?.takeIf { it.isNotBlank() } ?: id,
        provider = providerName,
        format = format,
        language = threeLetterISOLanguageName,
        author = author,
        comment = comment,
        downloadCount = downloadCount,
        rating = communityRating,
        hashMatch = isHashMatch,
        isForced = isForced,
        isHearingImpaired = isHearingImpaired,
    )
}

/** 下载字幕的结果：新字幕在版本里的序号。 */
@Serializable
internal data class SubtitleDownloadResultDto(val newIndex: Int? = null)

/** 局域网发现时服务器的回复。 */
@Serializable
internal data class DiscoveryReplyDto(val id: String? = null, val name: String? = null, val address: String? = null)

@Serializable
internal data class ItemsResultDto(val items: List<BaseItemDto> = emptyList(), val totalRecordCount: Int = 0)

@Serializable
internal data class BaseItemDto(
    val id: String = "",
    val name: String? = null,
    val originalTitle: String? = null,
    /** 分成几个文件的影片有几段；一般没有。 */
    val partCount: Int? = null,
    val canDelete: Boolean? = null,
    /** 排序用的名称，请求里要带 Fields=SortName 才有。 */
    val sortName: String? = null,
    val type: String? = null,
    val collectionType: String? = null,
    val seriesId: String? = null,
    val seriesName: String? = null,
    val seasonId: String? = null,
    val seasonName: String? = null,
    val indexNumber: Int? = null,
    val indexNumberEnd: Int? = null,
    val parentIndexNumber: Int? = null,
    val productionYear: Int? = null,
    val runTimeTicks: Long? = null,
    val overview: String? = null,
    val genres: List<String>? = null,
    val officialRating: String? = null,
    val communityRating: Float? = null,
    val criticRating: Float? = null,
    /** ISO 8601 时间，比如 2019-03-29T00:00:00.0000000Z。 */
    val endDate: String? = null,
    val status: String? = null,
    /** Virtual 是服务器按剧集资料补出来、实际没有文件的集或季。 */
    val locationType: String? = null,
    /** 文件夹（季）里有几项；请求时要在 Fields 里加 ChildCount。 */
    val childCount: Int? = null,
    /** 剧集里一共有几集；请求时要在 Fields 里加 RecursiveItemCount。 */
    val recursiveItemCount: Int? = null,
    val userData: UserDataDto? = null,
    val imageTags: Map<String, String>? = null,
    val backdropImageTags: List<String>? = null,
    val parentBackdropItemId: String? = null,
    val parentBackdropImageTags: List<String>? = null,
    val parentLogoItemId: String? = null,
    val parentLogoImageTag: String? = null,
    val parentThumbItemId: String? = null,
    val parentThumbImageTag: String? = null,
    val seriesPrimaryImageTag: String? = null,
    val mediaSources: List<MediaSourceDto>? = null,
    val chapters: List<ChapterDto>? = null,
    val people: List<PersonDto>? = null,
    val genreItems: List<NamedIdDto>? = null,
    val studios: List<NamedIdDto>? = null,
    val tagItems: List<NamedIdDto>? = null,
    /** 入库时间，ISO 8601。列表里要用 Fields 请求 DateCreated 才有。 */
    val dateCreated: String? = null,
    /** 人物的生日，ISO 8601 时间。 */
    val premiereDate: String? = null,
    /** 人物的出生地。 */
    val productionLocations: List<String>? = null,
)

/** 类型、制作公司或标签。这里的 [id] 是数字，和条目的 ID 不同。 */
@Serializable
internal data class NamedIdDto(val name: String? = null, val id: JsonPrimitive? = null)

/** 媒体库里出现过的类型、年份、分级等，一种一个接口。分级这种没有自己页面的，[NamedIdDto.id] 不一定有。 */
@Serializable
internal data class NamedValuesDto(val items: List<NamedIdDto> = emptyList())

/** 只有类型和制作公司的一部作品，算各有多少部用，见 [countFacets]。 */
@Serializable
internal data class FacetedItemDto(val genreItems: List<NamedIdDto>? = null, val studios: List<NamedIdDto>? = null)

@Serializable
internal data class FacetedPageDto(val items: List<FacetedItemDto> = emptyList())

/** 条目里的一位演职人员。[type] 是 Actor、Director、Writer、Producer、GuestStar、Composer 等。 */
@Serializable
internal data class PersonDto(
    val id: String? = null,
    val name: String? = null,
    val role: String? = null,
    val type: String? = null,
    val primaryImageTag: String? = null,
)

@Serializable
internal data class UserDataDto(
    val playbackPositionTicks: Long? = null,
    val playedPercentage: Double? = null,
    val played: Boolean? = null,
    val unplayedItemCount: Int? = null,
    val isFavorite: Boolean? = null,
    /** 列表里要用 Fields 请求 UserDataLastPlayedDate 才有。 */
    val lastPlayedDate: String? = null,
)

@Serializable
internal data class MediaSourceDto(
    val id: String? = null,
    /** Default、Grouping，没有文件的是 Placeholder。 */
    val type: String? = null,
    val name: String? = null,
    val container: String? = null,
    val size: Long? = null,
    val bitrate: Int? = null,
    val mediaStreams: List<MediaStreamDto>? = null,
    val defaultAudioStreamIndex: Int? = null,
    val defaultSubtitleStreamIndex: Int? = null,
    val transcodingUrl: String? = null,
    /** 有的版本章节只在条目上，有的只在版本上。 */
    val chapters: List<ChapterDto>? = null,
)

@Serializable
internal data class MediaStreamDto(
    val index: Int = 0,
    /** Video、Audio、Subtitle、Attachment 等。 */
    val type: String? = null,
    val codec: String? = null,
    val profile: String? = null,
    val language: String? = null,
    val title: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val bitDepth: Int? = null,
    val realFrameRate: Float? = null,
    val averageFrameRate: Float? = null,
    /** SDR 或 HDR。 */
    val videoRange: String? = null,
    /** None、Hdr10、Hdr10Plus、HyperLogGamma、DolbyVision。 */
    val extendedVideoType: String? = null,
    /** 杜比视界时是 DoviProfile81 这样的配置，后两位是 Profile 和兼容层。 */
    val extendedVideoSubType: String? = null,
    val isInterlaced: Boolean = false,
    val channels: Int? = null,
    val isDefault: Boolean = false,
    val isForced: Boolean = false,
    val isExternal: Boolean = false,
    val isHearingImpaired: Boolean = false,
    val mimeType: String? = null,
    /** 附件的文件名在这里。 */
    val path: String? = null,
)

/** 章节。Emby 把片头片尾的标记也放在章节里，用 [markerType] 区分。 */
@Serializable
internal data class ChapterDto(
    val startPositionTicks: Long = 0,
    val name: String? = null,
    val imageTag: String? = null,
    /** Chapter、IntroStart、IntroEnd、CreditsStart；4.11 起还有 CreditsEnd 等。 */
    val markerType: String? = null,
    val chapterIndex: Int? = null,
)

/** `/Items/{Id}/ThumbnailSet`：服务器生成的拖动预览缩略图，每张一个时间点。 */
@Serializable
internal data class ThumbnailSetDto(val aspectRatio: Double? = null, val thumbnails: List<ThumbnailDto> = emptyList())

@Serializable
internal data class ThumbnailDto(val positionTicks: Long = 0)

@Serializable
internal data class PlaybackInfoRequestDto(
    val userId: String,
    val maxStreamingBitrate: Int,
    val audioStreamIndex: Int?,
    val subtitleStreamIndex: Int,
    val maxAudioChannels: Int,
    val mediaSourceId: String,
    val deviceProfile: DeviceProfileDto,
    val enableDirectPlay: Boolean,
    val enableDirectStream: Boolean,
    val enableTranscoding: Boolean,
    val allowVideoStreamCopy: Boolean,
    val allowAudioStreamCopy: Boolean,
    val isPlayback: Boolean,
    val autoOpenLiveStream: Boolean,
)

@Serializable
internal data class DeviceProfileDto(
    val name: String,
    val maxStreamingBitrate: Int,
    val directPlayProfiles: List<DirectPlayProfileDto> = emptyList(),
    val transcodingProfiles: List<TranscodingProfileDto>,
    val codecProfiles: List<CodecProfileDto>,
    val subtitleProfiles: List<SubtitleProfileDto> = emptyList(),
)

@Serializable
internal data class DirectPlayProfileDto(val container: String, val type: String)

@Serializable
internal data class TranscodingProfileDto(
    val container: String,
    val type: String,
    val videoCodec: String,
    val audioCodec: String,
    val protocol: String,
    val context: String,
    val maxAudioChannels: String,
    val minSegments: Int,
    val breakOnNonKeyFrames: Boolean,
    val copyTimestamps: Boolean,
)

@Serializable
internal data class CodecProfileDto(val type: String, val codec: String, val conditions: List<ProfileConditionDto>)

@Serializable
internal data class ProfileConditionDto(
    val condition: String,
    val property: String,
    val value: String,
    val isRequired: Boolean,
)

@Serializable
internal data class SubtitleProfileDto(val format: String, val method: String)

@Serializable
internal data class PlaybackInfoResponseDto(
    val mediaSources: List<MediaSourceDto> = emptyList(),
    val playSessionId: String? = null,
    /** NotAllowed、NoCompatibleStream、RateLimitExceeded。 */
    val errorCode: String? = null,
)

/** 开始、进度、结束三种报告共用；结束时服务器只看其中一部分字段。 */
@Serializable
internal data class PlaybackProgressDto(
    val itemId: String,
    val mediaSourceId: String,
    val playSessionId: String,
    val positionTicks: Long,
    val isPaused: Boolean? = null,
    val audioStreamIndex: Int? = null,
    val subtitleStreamIndex: Int? = null,
    val playMethod: String? = null,
    val canSeek: Boolean? = null,
    val eventName: String? = null,
)

/** 删除一个条目时会删掉的文件和文件夹。 */
@Serializable
internal data class DeleteInfoDto(val paths: List<String>? = null)
