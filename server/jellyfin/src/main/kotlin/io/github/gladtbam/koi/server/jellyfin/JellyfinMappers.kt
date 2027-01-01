package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.AccountInfo
import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.CastMember
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.FilmPart
import io.github.gladtbam.koi.core.model.Genre
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaAttachment
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.MissingEpisode
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.PersonDetail
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.Studio
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.model.TrickplayInfo
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.core.model.VideoStream
import io.github.gladtbam.koi.core.model.fileNameIn
import io.github.gladtbam.koi.core.model.mergedByPerson
import io.github.gladtbam.koi.core.model.toCalendarDate
import io.github.gladtbam.koi.server.common.CardImage
import io.github.gladtbam.koi.server.common.TICKS_PER_MILLISECOND
import io.github.gladtbam.koi.server.common.backdropOf
import io.github.gladtbam.koi.server.common.imageUrl
import io.github.gladtbam.koi.server.common.isContinuing
import io.github.gladtbam.koi.server.common.mediaItem
import io.github.gladtbam.koi.server.common.normalizedChapters
import io.github.gladtbam.koi.server.common.trackLanguage
import io.github.gladtbam.koi.server.common.trackTitle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.ChapterInfo
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaSourceType
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.RemoteSubtitleInfo
import org.jellyfin.sdk.model.api.TrickplayInfoDto
import org.jellyfin.sdk.model.api.UserDto
import org.jellyfin.sdk.model.api.UserPolicy
import org.jellyfin.sdk.model.api.VideoRangeType

/**
 * 服务器偶尔会把同一项列两次（同一个文件在两个媒体库里、插件自己拼的列表），列表页用 ID 区分各项，重复的会让页面崩溃。
 * 分页的列表要按服务器给的数量算下一页从哪里开始，不能在这里去重。
 */
internal fun List<CardItemDto>.toMediaItems(baseUrl: String): List<MediaItem> =
    map { it.toMediaItem(baseUrl) }.distinctBy { it.id }

internal fun CardItemDto.toMediaItem(baseUrl: String): MediaItem = mediaItem(
    id = id.toString(),
    type = type.toMediaType(),
    name = name,
    originalTitle = originalTitle,
    seriesId = seriesId?.toString(),
    seriesName = seriesName,
    seasonId = seasonId?.toString(),
    indexNumber = indexNumber,
    indexNumberEnd = indexNumberEnd,
    parentIndexNumber = parentIndexNumber,
    productionYear = productionYear,
    runTimeTicks = runTimeTicks,
    partCount = partCount,
    communityRating = communityRating,
    recursiveItemCount = recursiveItemCount,
    status = status,
    overview = overview,
    playbackPositionTicks = userData?.playbackPositionTicks,
    playedPercentage = userData?.playedPercentage,
    played = userData?.played,
    favorite = userData?.isFavorite,
    unplayedItemCount = userData?.unplayedItemCount,
    screenshotPrimary = type == BaseItemKind.EPISODE || type == BaseItemKind.VIDEO,
) { cardImage(baseUrl, it) }

private fun CardItemDto.cardImage(baseUrl: String, image: CardImage): ItemImage? = when (image) {
    CardImage.PRIMARY -> image(baseUrl, id, ImageType.PRIMARY, imageTags?.get(ImageType.PRIMARY))
    CardImage.THUMB -> image(baseUrl, id, ImageType.THUMB, imageTags?.get(ImageType.THUMB))
    CardImage.BACKDROP -> image(baseUrl, id, ImageType.BACKDROP, backdropImageTags?.firstOrNull(), index = 0)
    CardImage.LOGO -> image(baseUrl, id, ImageType.LOGO, imageTags?.get(ImageType.LOGO))
    CardImage.PARENT_LOGO -> image(baseUrl, parentLogoItemId, ImageType.LOGO, parentLogoImageTag)
    CardImage.SERIES_PRIMARY -> image(baseUrl, seriesId, ImageType.PRIMARY, seriesPrimaryImageTag)
    CardImage.PARENT_THUMB -> image(baseUrl, parentThumbItemId, ImageType.THUMB, parentThumbImageTag)
    CardImage.PARENT_BACKDROP -> image(
        baseUrl,
        parentBackdropItemId,
        ImageType.BACKDROP,
        parentBackdropImageTags?.firstOrNull(),
        index = 0,
    )
}

/** 没有首播日期的排不进日历，返回 null。 */
internal fun CardItemDto.toUpcomingEpisode(baseUrl: String): UpcomingEpisode? {
    val airDate = airDate() ?: return null
    return UpcomingEpisode(toMediaItem(baseUrl), airDate, available = locationType != LocationType.VIRTUAL)
}

internal fun CardItemDto.toMissingEpisode(baseUrl: String): MissingEpisode =
    MissingEpisode(toMediaItem(baseUrl), seasonName = seasonName?.takeIf { it.isNotBlank() }, airDate = airDate())

private fun CardItemDto.airDate(): LocalDate? =
    premiereDate?.atZone(ZoneId.systemDefault())?.toInstant()?.toCalendarDate()

internal fun BaseItemDto.toItemDetail(baseUrl: String, card: CardItemDto = toCard()): ItemDetail = ItemDetail(
    item = card.toMediaItem(baseUrl),
    originalTitle = originalTitle?.takeIf { it.isNotBlank() && it != name },
    overview = overview?.takeIf { it.isNotBlank() },
    genres = genres.orEmpty(),
    officialRating = officialRating?.takeIf { it.isNotBlank() },
    communityRating = communityRating,
    criticRating = criticRating,
    // 和人物的生卒日期一样按日历日期取，不受本机时区影响
    premiereDate = premiereDate?.atZone(ZoneId.systemDefault())?.toInstant()?.toCalendarDate(),
    endYear = endDate?.atZone(ZoneId.systemDefault())?.toInstant()?.toCalendarDate()?.year,
    continuing = isContinuing(status),
    backdrop = backdropOf { card.cardImage(baseUrl, it) },
    // 没有文件的单集也给一个空壳版本，放不了
    versions = mediaSources.orEmpty().filter {
        it.type != MediaSourceType.PLACEHOLDER
    }.map { it.toMediaVersion(trickplay) },
    chapters = chapters.orEmpty().toChapters { index, tag -> card.image(baseUrl, id, ImageType.CHAPTER, tag, index) },
    people = people.orEmpty().map { it.toCastMember(baseUrl) }.mergedByPerson(),
    facets = TitleFacet.of(
        genres = genreItems.orEmpty().map { Genre(it.id.toString(), it.name.orEmpty()) },
        studios = studios.orEmpty().map { Studio(it.id.toString(), it.name.orEmpty()) },
        tags = tags.orEmpty(),
    ),
    partCount = partCount ?: 1,
    canDelete = canDelete == true,
    lastPlayed = card.lastPlayed,
)

private val CardItemDto.lastPlayed: Instant? get() = userData?.lastPlayedDate?.atZone(ZoneId.systemDefault())
    ?.toInstant()

internal fun CardItemDto.toFilmPart(baseUrl: String): FilmPart {
    val item = toMediaItem(baseUrl)
    return FilmPart(item.id, item.runTimeMillis, item.resumePositionMillis, lastPlayed)
}

internal fun BaseItemPerson.toCastMember(baseUrl: String): CastMember = CastMember(
    personId = id.toString(),
    name = name.orEmpty(),
    kinds = listOf(type.toPersonKind()),
    character = role?.trim()?.ifEmpty { null }?.takeIf { type == PersonKind.ACTOR || type == PersonKind.GUEST_STAR },
    image = primaryImageTag?.let { tag ->
        ItemImage(
            url = imageUrl(baseUrl, id.toString(), ImageType.PRIMARY.serialName, tag),
            blurHash = imageBlurHashes?.get(ImageType.PRIMARY)?.get(tag),
        )
    },
)

internal fun PersonKind.toPersonKind(): io.github.gladtbam.koi.core.model.PersonKind = when (this) {
    PersonKind.ACTOR -> io.github.gladtbam.koi.core.model.PersonKind.ACTOR
    PersonKind.GUEST_STAR -> io.github.gladtbam.koi.core.model.PersonKind.GUEST_STAR
    PersonKind.DIRECTOR -> io.github.gladtbam.koi.core.model.PersonKind.DIRECTOR
    PersonKind.WRITER -> io.github.gladtbam.koi.core.model.PersonKind.WRITER
    PersonKind.PRODUCER -> io.github.gladtbam.koi.core.model.PersonKind.PRODUCER
    PersonKind.COMPOSER -> io.github.gladtbam.koi.core.model.PersonKind.COMPOSER
    PersonKind.CREATOR -> io.github.gladtbam.koi.core.model.PersonKind.CREATOR
    else -> io.github.gladtbam.koi.core.model.PersonKind.OTHER
}

/** 搜索到的人；没有名字的返回 null，卡片上没有可显示的。 */
internal fun CardItemDto.toPerson(baseUrl: String): Person? {
    val name = name?.trim()?.ifEmpty { null } ?: return null
    return Person(id = id.toString(), name = name, image = cardImage(baseUrl, CardImage.PRIMARY))
}

/** 人物的资料。SDK 把时刻换算成了设备时区的本地时间，先换回时刻再还原日期。 */
internal fun BaseItemDto.toPersonDetail(baseUrl: String): PersonDetail = PersonDetail(
    id = id.toString(),
    name = name.orEmpty(),
    overview = overview?.trim()?.ifEmpty { null },
    birthDate = premiereDate?.atZone(ZoneId.systemDefault())?.toInstant()?.toCalendarDate(),
    deathDate = endDate?.atZone(ZoneId.systemDefault())?.toInstant()?.toCalendarDate(),
    birthPlace = productionLocations?.firstOrNull { it.isNotBlank() }?.trim(),
    image = toCard().image(baseUrl, id, ImageType.PRIMARY, imageTags?.get(ImageType.PRIMARY)),
)

/**
 * 只有一个从头开始的章节时等于没有章节。章节图片按服务器列表里的序号取，所以先编号再排序；
 * [image] 由序号和图片标签给出图片。
 */
internal fun List<ChapterInfo>.toChapters(
    image: (index: Int, tag: String) -> ItemImage? = { _, _ -> null },
): List<Chapter> = mapIndexed { index, chapter ->
    Chapter(
        startMillis = chapter.startPositionTicks / TICKS_PER_MILLISECOND,
        name = chapter.name?.trim()?.ifEmpty { null },
        image = chapter.imageTag?.let { image(index, it) },
    )
}.normalizedChapters()

/**
 * 服务器按版本 ID 和宽度给出缩略图信息。版本 ID 在这里可能带也可能不带连字符，比较时统一去掉；
 * 只有一个版本时不论 ID 都用它的。
 */
internal fun trickplayFor(
    versionId: String,
    trickplay: Map<String, Map<String, TrickplayInfoDto>?>?,
): List<TrickplayInfo> {
    if (trickplay.isNullOrEmpty()) return emptyList()
    fun normalize(id: String) = id.replace("-", "").lowercase()
    val byWidth = trickplay.entries.firstOrNull { normalize(it.key) == normalize(versionId) }?.value
        ?: trickplay.values.singleOrNull()
        ?: return emptyList()
    return byWidth.values
        .filter {
            it.width > 0 && it.height > 0 && it.tileWidth > 0 && it.tileHeight > 0 && it.thumbnailCount > 0 &&
                it.interval > 0
        }
        .map {
            TrickplayInfo(
                width = it.width,
                height = it.height,
                tileWidth = it.tileWidth,
                tileHeight = it.tileHeight,
                thumbnailCount = it.thumbnailCount,
                intervalMillis = it.interval,
            )
        }
        .sortedBy { it.width }
}

internal fun MediaSourceInfo.toMediaVersion(
    trickplay: Map<String, Map<String, TrickplayInfoDto>?>? = null,
): MediaVersion {
    val streams = mediaStreams.orEmpty()
    return MediaVersion(
        id = id.orEmpty(),
        name = name.orEmpty(),
        container = container,
        sizeBytes = size,
        bitrate = bitrate,
        video = streams.firstOrNull { it.type == MediaStreamType.VIDEO }?.toVideoStream(),
        audioTracks = streams.filter { it.type == MediaStreamType.AUDIO }.map { it.toAudioTrack() },
        subtitleTracks = streams.filter { it.type == MediaStreamType.SUBTITLE }.map { it.toSubtitleTrack() },
        defaultAudioIndex = defaultAudioStreamIndex,
        // Jellyfin 用 -1 表示默认不开字幕
        defaultSubtitleIndex = defaultSubtitleStreamIndex?.takeIf { it >= 0 },
        attachments = mediaAttachments.orEmpty().map {
            MediaAttachment(index = it.index, fileName = it.fileName, mimeType = it.mimeType)
        },
        trickplay = trickplayFor(id.orEmpty(), trickplay),
    )
}

private fun MediaStream.toVideoStream() = VideoStream(
    codec = codec,
    profile = profile,
    width = width,
    height = height,
    bitDepth = bitDepth,
    frameRate = realFrameRate ?: averageFrameRate,
    dynamicRange = videoRangeType.toDynamicRange(),
    interlaced = isInterlaced,
)

private fun MediaStream.toAudioTrack() = AudioTrack(
    index = index,
    codec = codec,
    profile = profile,
    language = trackLanguage(language),
    title = trackTitle(title),
    channels = channels,
    isDefault = isDefault,
    isExternal = isExternal,
)

private fun MediaStream.toSubtitleTrack() = SubtitleTrack(
    index = index,
    codec = codec,
    language = trackLanguage(language),
    title = trackTitle(title),
    isDefault = isDefault,
    isForced = isForced,
    isExternal = isExternal,
    isHearingImpaired = isHearingImpaired,
    fileName = path.takeIf { isExternal }?.let(::fileNameIn),
)

internal fun VideoRangeType?.toDynamicRange(): DynamicRange = when (this) {
    VideoRangeType.SDR -> DynamicRange.SDR
    VideoRangeType.HDR10 -> DynamicRange.HDR10
    VideoRangeType.HDR10_PLUS -> DynamicRange.HDR10_PLUS
    VideoRangeType.HLG -> DynamicRange.HLG
    VideoRangeType.DOVI -> DynamicRange.DOLBY_VISION
    // 增强层（EL）的基础层也是 HDR10
    VideoRangeType.DOVI_WITH_HDR10,
    VideoRangeType.DOVI_WITH_HDR10_PLUS,
    VideoRangeType.DOVI_WITH_EL,
    VideoRangeType.DOVI_WITH_ELHDR10_PLUS,
    -> DynamicRange.DOLBY_VISION_HDR10
    VideoRangeType.DOVI_WITH_HLG -> DynamicRange.DOLBY_VISION_HLG
    VideoRangeType.DOVI_WITH_SDR -> DynamicRange.DOLBY_VISION_SDR
    VideoRangeType.DOVI_INVALID, VideoRangeType.UNKNOWN, null -> DynamicRange.UNKNOWN
}

internal fun BaseItemDto.toMediaLibrary(baseUrl: String): MediaLibrary = MediaLibrary(
    id = id.toString(),
    name = name.orEmpty(),
    type = collectionType.toLibraryType(),
    image = toCard().image(baseUrl, id, ImageType.PRIMARY, imageTags?.get(ImageType.PRIMARY)),
)

/** [ids] 里 [current] 前面的一个；[current] 是第一个或者不在里面时为 null。 */
internal fun <T> itemBefore(ids: List<T>, current: T): T? {
    val index = ids.indexOf(current)
    return if (index > 0) ids[index - 1] else null
}

/** 这类条目在搜索页上归到哪一类；搜索页不列的类型为 null。 */
internal fun BaseItemKind.toSearchCategory(): SearchCategory? = when (this) {
    BaseItemKind.MOVIE -> SearchCategory.MOVIES
    BaseItemKind.SERIES -> SearchCategory.SERIES
    BaseItemKind.EPISODE -> SearchCategory.EPISODES
    BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO -> SearchCategory.VIDEOS
    BaseItemKind.BOX_SET -> SearchCategory.COLLECTIONS
    else -> null
}

internal fun BaseItemKind.toMediaType(): MediaType = when (this) {
    BaseItemKind.MOVIE -> MediaType.MOVIE
    BaseItemKind.SERIES -> MediaType.SERIES
    BaseItemKind.SEASON -> MediaType.SEASON
    BaseItemKind.EPISODE -> MediaType.EPISODE
    BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO, BaseItemKind.TRAILER -> MediaType.VIDEO
    BaseItemKind.FOLDER, BaseItemKind.COLLECTION_FOLDER, BaseItemKind.BOX_SET, BaseItemKind.USER_VIEW ->
        MediaType.FOLDER
    else -> MediaType.OTHER
}

internal fun CollectionType?.toLibraryType(): LibraryType = when (this) {
    CollectionType.MOVIES -> LibraryType.MOVIES
    CollectionType.TVSHOWS -> LibraryType.TV_SHOWS
    CollectionType.HOMEVIDEOS -> LibraryType.HOME_VIDEOS
    CollectionType.MUSICVIDEOS -> LibraryType.MUSIC_VIDEOS
    // 没有指定类型或者“混合内容”的库
    null, CollectionType.UNKNOWN, CollectionType.FOLDERS -> LibraryType.MIXED
    CollectionType.MUSIC -> LibraryType.MUSIC
    CollectionType.BOOKS -> LibraryType.BOOKS
    CollectionType.PHOTOS -> LibraryType.PHOTOS
    CollectionType.LIVETV -> LibraryType.LIVE_TV
    CollectionType.PLAYLISTS -> LibraryType.PLAYLISTS
    CollectionType.BOXSETS -> LibraryType.COLLECTIONS
    CollectionType.TRAILERS -> LibraryType.OTHER
}

/** 条目的模糊预览按图片类型和标签查找，上级的图片也在同一张表里。 */
private fun CardItemDto.image(
    baseUrl: String,
    itemId: UUID?,
    type: ImageType,
    tag: String?,
    index: Int? = null,
): ItemImage? {
    if (itemId == null || tag == null) return null
    return ItemImage(
        url = imageUrl(baseUrl, itemId.toString(), type.serialName, tag, index),
        blurHash = imageBlurHashes?.get(type)?.get(tag),
    )
}

/** 没有 Policy 的服务器（不该出现）当作都允许，真不允许时服务器会拒绝。 */
internal fun UserDto.toAccountInfo(): AccountInfo = AccountInfo(
    permissions = policy.toPlaybackPermissions(),
    avatarPath = primaryImageTag?.let { "/UserImage?userId=$id&tag=$it" },
    syncPlay = policy?.syncPlayAccess.toAccess(),
    administrator = policy?.isAdministrator == true,
)

internal fun UserPolicy?.toPlaybackPermissions(): PlaybackPermissions = this?.let {
    PlaybackPermissions(
        remux = it.enablePlaybackRemuxing,
        videoTranscoding = it.enableVideoPlaybackTranscoding,
        audioTranscoding = it.enableAudioPlaybackTranscoding,
        // 服务器只看这一项，管理员也要打开（UserPermissionHandler）
        remoteSubtitles = it.enableSubtitleManagement,
    )
} ?: PlaybackPermissions.ALL

/** 搜到的字幕；没有编号的下载不了，跳过。 */
internal fun RemoteSubtitleInfo.toRemoteSubtitle(): RemoteSubtitle? {
    val id = id?.takeIf { it.isNotBlank() } ?: return null
    return RemoteSubtitle(
        id = id,
        name = name?.takeIf { it.isNotBlank() } ?: id,
        provider = providerName,
        format = format,
        language = threeLetterIsoLanguageName,
        author = author,
        comment = comment,
        downloadCount = downloadCount,
        rating = communityRating,
        isForced = forced == true,
        isHearingImpaired = hearingImpaired == true,
        machineTranslated = machineTranslated == true || aiTranslated == true,
    )
}

/**
 * 版本的编号是 32 位十六进制、不带连字符的 Jellyfin 条目编号（多版本时每个版本是一个条目），
 * 换成 UUID；不是这种格式时返回 null。
 */
internal fun jellyfinIdOrNull(id: String): UUID? {
    val hex = id.replace("-", "")
    if (hex.length != 32 || !hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    return UUID.fromString(
        "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-" +
            "${hex.substring(16, 20)}-${hex.substring(20)}",
    )
}
