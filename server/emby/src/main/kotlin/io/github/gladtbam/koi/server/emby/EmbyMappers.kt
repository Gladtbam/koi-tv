package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.CastMember
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.Genre
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaAttachment
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PersonDetail
import io.github.gladtbam.koi.core.model.PersonKind
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.SegmentType
import io.github.gladtbam.koi.core.model.Studio
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.model.TrickplayInfo
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.core.model.VideoStream
import io.github.gladtbam.koi.core.model.mergedByPerson
import io.github.gladtbam.koi.core.model.toCalendarDate
import io.github.gladtbam.koi.server.common.TICKS_PER_MILLISECOND
import io.github.gladtbam.koi.server.common.normalizedChapters
import io.github.gladtbam.koi.server.common.trackLanguage
import io.github.gladtbam.koi.server.common.trackTitle
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/** 服务器重新编码图片时的 JPEG 质量。 */
private const val IMAGE_QUALITY = 90

private const val TYPE_EPISODE = "Episode"
private const val TYPE_MOVIE = "Movie"
private const val TYPE_SEASON = "Season"
private const val TYPE_SERIES = "Series"
private const val TYPE_VIDEO = "Video"

/** 服务器按剧集资料补出来、实际没有文件的集和季。 */
internal val BaseItemDto.isVirtual: Boolean get() = locationType.equals("Virtual", ignoreCase = true)

/**
 * 没有可播放内容的季。单集直接放在剧集文件夹里（没有季文件夹）时，服务器补出来的季也是 Virtual，
 * 但里面有真的单集，要留着；所以只去掉里面什么都没有的。
 */
internal val BaseItemDto.isEmptyVirtualSeason: Boolean get() = isVirtual && (childCount ?: 0) == 0

/** 按顺序排好的单集 [episodes] 里，[episodeId] 前面最近的一个有文件的集；没有时为 null。 */
internal fun playableBefore(episodes: List<BaseItemDto>, episodeId: String): BaseItemDto? {
    val index = episodes.indexOfFirst { it.id == episodeId }
    if (index <= 0) return null
    return episodes.subList(0, index).lastOrNull { !it.isVirtual }
}

/**
 * 服务器偶尔会把同一项列两次（同一个文件在两个媒体库里、插件自己拼的列表），列表页用 ID 区分各项，重复的会让页面崩溃。
 * 分页的列表要按服务器给的数量算下一页从哪里开始，不能在这里去重。
 */
internal fun List<BaseItemDto>.toMediaItems(baseUrl: String): List<MediaItem> = map { it.toMediaItem(baseUrl) }.distinctBy { it.id }

internal fun BaseItemDto.toMediaItem(baseUrl: String): MediaItem {
    val position = userData?.playbackPositionTicks ?: 0L
    return MediaItem(
        id = id,
        type = type.toMediaType(),
        name = name.orEmpty(),
        seriesId = seriesId,
        seriesName = seriesName,
        seasonId = seasonId.takeIf { type == TYPE_EPISODE },
        seasonNumber = when (type) {
            TYPE_EPISODE -> parentIndexNumber
            TYPE_SEASON -> indexNumber
            else -> null
        },
        episodeNumber = indexNumber.takeIf { type == TYPE_EPISODE },
        productionYear = productionYear,
        runTimeMillis = runTimeTicks?.div(TICKS_PER_MILLISECOND),
        overview = overview?.takeIf { it.isNotBlank() },
        progress = userData?.playedPercentage
            ?.takeIf { position > 0 }
            ?.let { (it / 100).toFloat().coerceIn(0f, 1f) },
        resumePositionMillis = (position / TICKS_PER_MILLISECOND).takeIf { it > 0 },
        played = userData?.played == true,
        favorite = userData?.isFavorite == true,
        unplayedCount = userData?.unplayedItemCount?.takeIf { type == TYPE_SERIES || type == TYPE_SEASON },
        poster = posterImage(baseUrl),
        thumb = thumbImage(baseUrl),
        backdrop = backdropImage(baseUrl),
        logo = image(baseUrl, id, IMAGE_LOGO, imageTags?.get(IMAGE_LOGO)).takeIf { type == TYPE_MOVIE || type == TYPE_SERIES },
    )
}

/** 没有首播日期的排不进日历，返回 null。 */
internal fun BaseItemDto.toUpcomingEpisode(baseUrl: String): UpcomingEpisode? {
    val airDate = calendarDate(premiereDate) ?: return null
    return UpcomingEpisode(toMediaItem(baseUrl), airDate, available = !isVirtual)
}

/** [thumbnails] 是服务器生成的拖动预览缩略图，没有时为 null。 */
internal fun BaseItemDto.toItemDetail(baseUrl: String, thumbnails: TrickplayInfo? = null): ItemDetail = ItemDetail(
    item = toMediaItem(baseUrl),
    originalTitle = originalTitle?.takeIf { it.isNotBlank() && it != name },
    overview = overview?.takeIf { it.isNotBlank() },
    genres = genres.orEmpty(),
    officialRating = officialRating?.takeIf { it.isNotBlank() },
    communityRating = communityRating,
    criticRating = criticRating,
    // 和人物的生卒日期一样按日历日期取
    premiereDate = calendarDate(premiereDate),
    endYear = calendarDate(endDate)?.year,
    continuing = status.equals("Continuing", ignoreCase = true),
    backdrop = backdropImage(baseUrl),
    versions = mediaSources.orEmpty().map { it.toMediaVersion(listOfNotNull(thumbnails)) },
    chapters = markerChapters.toChapters { index, tag -> image(baseUrl, id, IMAGE_CHAPTER, tag, index) },
    people = people.orEmpty().mapNotNull { it.toCastMember(baseUrl) }.mergedByPerson(),
    // 片头片尾也标在这些章节里，播放时不用为了它们再读一次条目
    segments = markerSegments(markerChapters, runTimeTicks).takeIf { mediaSources?.isNotEmpty() == true },
    facets = TitleFacet.of(
        genres = genreItems.named { id, name -> Genre(id, name) },
        studios = studios.named { id, name -> Studio(id, name) },
        tags = tagItems.orEmpty().mapNotNull { it.name },
    ),
)

private fun <T> List<NamedIdDto>?.named(create: (id: String, name: String) -> T): List<T> =
    orEmpty().mapNotNull { create(it.id?.content ?: return@mapNotNull null, it.name ?: return@mapNotNull null) }

/** 条目的章节，包括片头片尾标记。有些版本的 Emby 只在版本（媒体源）上给章节，这时取第一个版本的。 */
internal val BaseItemDto.markerChapters: List<ChapterDto>
    get() = chapters?.takeIf { it.isNotEmpty() } ?: mediaSources?.firstOrNull()?.chapters.orEmpty()

/** 没有 ID 的人物打不开人物页，跳过。 */
internal fun PersonDto.toCastMember(baseUrl: String): CastMember? {
    val personId = id?.takeIf { it.isNotEmpty() } ?: return null
    val kind = personKind(type)
    return CastMember(
        personId = personId,
        name = name.orEmpty(),
        kinds = listOf(kind),
        character = role?.trim()?.ifEmpty { null }?.takeIf { kind == PersonKind.ACTOR || kind == PersonKind.GUEST_STAR },
        image = image(baseUrl, personId, IMAGE_PRIMARY, primaryImageTag),
    )
}

private fun personKind(type: String?): PersonKind = when (type) {
    "Actor" -> PersonKind.ACTOR
    "GuestStar" -> PersonKind.GUEST_STAR
    "Director" -> PersonKind.DIRECTOR
    "Writer" -> PersonKind.WRITER
    "Producer" -> PersonKind.PRODUCER
    "Composer" -> PersonKind.COMPOSER
    "Creator" -> PersonKind.CREATOR
    else -> PersonKind.OTHER
}

/** 人物的资料。 */
internal fun BaseItemDto.toPersonDetail(baseUrl: String): PersonDetail = PersonDetail(
    id = id,
    name = name.orEmpty(),
    overview = overview?.trim()?.ifEmpty { null },
    birthDate = calendarDate(premiereDate),
    deathDate = calendarDate(endDate),
    birthPlace = productionLocations?.firstOrNull { it.isNotBlank() }?.trim(),
    image = image(baseUrl, id, IMAGE_PRIMARY, imageTags?.get(IMAGE_PRIMARY)),
)

/** 服务器记的生卒时刻还原成日期，格式不对时为 null。 */
internal fun calendarDate(value: String?): LocalDate? = instant(value)?.toCalendarDate()

/** 服务器写的时刻，格式不对时为 null。 */
internal fun instant(value: String?): Instant? {
    if (value.isNullOrBlank()) return null
    return try {
        OffsetDateTime.parse(value).toInstant()
    } catch (_: DateTimeParseException) {
        null
    }
}

/**
 * 普通章节。Emby 把片头片尾的标记也放在章节列表里，这里去掉。只有一个从头开始的章节时等于没有章节。
 * 章节图片按服务器给的章节序号取，没有序号时用列表里的位置。
 */
internal fun List<ChapterDto>.toChapters(image: (index: Int, tag: String) -> ItemImage? = { _, _ -> null }): List<Chapter> =
    mapIndexedNotNull { position, chapter ->
        if (!chapter.isPlainChapter) return@mapIndexedNotNull null
        val index = chapter.chapterIndex ?: position
        Chapter(
            startMillis = chapter.startPositionTicks / TICKS_PER_MILLISECOND,
            name = chapter.name?.trim()?.ifEmpty { null },
            image = chapter.imageTag?.let { image(index, it) },
        )
    }.normalizedChapters()

private val ChapterDto.isPlainChapter: Boolean
    get() = markerType == null || markerType.equals("Chapter", ignoreCase = true)

/**
 * 服务器标出的片头、片尾和广告。Emby 只标开始和结束的时间点：片头是 IntroStart 到 IntroEnd，
 * 片尾从 CreditsStart 到 CreditsEnd（4.11 起才有），没有结束点时一直到片子结束。
 * 没有 IntroStart 只有 IntroEnd 时，片头从头开始。
 */
internal fun markerSegments(chapters: List<ChapterDto>, runTimeTicks: Long?): List<MediaSegment> {
    val markers = chapters.filterNot { it.isPlainChapter }.sortedBy { it.startPositionTicks }
    fun first(type: String, from: Long = 0) =
        markers.firstOrNull { it.markerType.equals(type, ignoreCase = true) && it.startPositionTicks >= from }?.startPositionTicks
    val segments = mutableListOf<MediaSegment>()
    fun add(type: SegmentType, start: Long, end: Long?) {
        val endTicks = end ?: return
        if (endTicks > start) segments += MediaSegment(type, start / TICKS_PER_MILLISECOND, endTicks / TICKS_PER_MILLISECOND)
    }
    val introEnd = first(MARKER_INTRO_END)
    if (introEnd != null) {
        val introStart = markers.lastOrNull {
            it.markerType.equals(MARKER_INTRO_START, ignoreCase = true) && it.startPositionTicks < introEnd
        }?.startPositionTicks ?: 0L
        add(SegmentType.INTRO, introStart, introEnd)
    }
    first(MARKER_CREDITS_START)?.let { start -> add(SegmentType.OUTRO, start, first(MARKER_CREDITS_END, start) ?: runTimeTicks) }
    var from = 0L
    while (true) {
        val start = first(MARKER_COMMERCIALS_START, from) ?: break
        val end = first(MARKER_COMMERCIALS_END, start) ?: break
        add(SegmentType.COMMERCIAL, start, end)
        // 结束标记和开始标记在同一时刻时 end == start，不往后挪就会一直找到同一对
        from = maxOf(end, start + 1)
    }
    return segments.sortedBy { it.startMillis }
}

private const val MARKER_INTRO_START = "IntroStart"
private const val MARKER_INTRO_END = "IntroEnd"
private const val MARKER_CREDITS_START = "CreditsStart"
private const val MARKER_CREDITS_END = "CreditsEnd"
private const val MARKER_COMMERCIALS_START = "CommercialsStart"
private const val MARKER_COMMERCIALS_END = "CommercialsEnd"

/**
 * 服务器生成的缩略图：Emby 每个时间点一张 JPEG，打包在一个 BIF 文件里。
 * 套用 [TrickplayInfo] 时每张“拼图”只有一张缩略图，第 n 张拼图就是 BIF 里的第 n 张图。
 * 间隔按前两张的时间差算；只有一张时没有意义，当作没有缩略图。
 */
internal fun ThumbnailSetDto.toTrickplayInfo(width: Int): TrickplayInfo? {
    if (thumbnails.size < 2) return null
    val positions = thumbnails.map { it.positionTicks }.sorted()
    val interval = ((positions[1] - positions[0]) / TICKS_PER_MILLISECOND).toInt()
    val ratio = aspectRatio?.takeIf { it > 0 } ?: DEFAULT_ASPECT_RATIO
    if (interval <= 0) return null
    return TrickplayInfo(
        width = width,
        height = (width / ratio).toInt().coerceAtLeast(1),
        tileWidth = 1,
        tileHeight = 1,
        thumbnailCount = thumbnails.size,
        intervalMillis = interval,
    )
}

private const val DEFAULT_ASPECT_RATIO = 16.0 / 9

internal fun MediaSourceDto.toMediaVersion(trickplay: List<TrickplayInfo> = emptyList()): MediaVersion {
    val streams = mediaStreams.orEmpty()
    val subtitles = streams.filter { it.type == STREAM_SUBTITLE }
    return MediaVersion(
        id = id.orEmpty(),
        name = name.orEmpty(),
        container = container,
        sizeBytes = size,
        bitrate = bitrate,
        video = streams.firstOrNull { it.type == STREAM_VIDEO }?.toVideoStream(),
        audioTracks = streams.filter { it.type == STREAM_AUDIO }.map { it.toAudioTrack() },
        subtitleTracks = subtitles.map { it.toSubtitleTrack() },
        defaultAudioIndex = defaultAudioStreamIndex,
        // Jellyfin 的条目接口会按用户的字幕设置算出默认字幕，Emby 的不算、不给这个字段。
        // 没给时用文件里标为默认的字幕，其次是强制字幕；服务器明确给 -1 时不开字幕
        defaultSubtitleIndex = when (val index = defaultSubtitleStreamIndex) {
            null -> (subtitles.firstOrNull { it.isDefault } ?: subtitles.firstOrNull { it.isForced })?.index
            else -> index.takeIf { it >= 0 }
        },
        // Emby 的附件是一种流，文件名在 Path 里
        attachments = streams.filter { it.type == STREAM_ATTACHMENT }.map {
            MediaAttachment(index = it.index, fileName = it.path ?: it.title, mimeType = it.mimeType)
        },
        trickplay = trickplay,
    )
}

internal const val STREAM_VIDEO = "Video"
internal const val STREAM_AUDIO = "Audio"
internal const val STREAM_SUBTITLE = "Subtitle"
internal const val STREAM_ATTACHMENT = "Attachment"

private fun MediaStreamDto.toVideoStream() = VideoStream(
    codec = codec,
    profile = profile,
    width = width,
    height = height,
    bitDepth = bitDepth,
    frameRate = realFrameRate ?: averageFrameRate,
    dynamicRange = dynamicRange(videoRange, extendedVideoType, extendedVideoSubType),
    interlaced = isInterlaced,
)

private fun MediaStreamDto.toAudioTrack() = AudioTrack(
    index = index,
    codec = codec,
    profile = profile,
    language = trackLanguage(language),
    title = trackTitle(title),
    channels = channels,
    isDefault = isDefault,
    isExternal = isExternal,
)

private fun MediaStreamDto.toSubtitleTrack() = SubtitleTrack(
    index = index,
    codec = codec,
    language = trackLanguage(language),
    title = trackTitle(title),
    isDefault = isDefault,
    isForced = isForced,
    isExternal = isExternal,
    isHearingImpaired = isHearingImpaired,
)

/**
 * Emby 的动态范围分两层：ExtendedVideoType 是大类，杜比视界时 ExtendedVideoSubType 写明配置，
 * 比如 DoviProfile81 是 Profile 8、兼容层 1（HDR10）。兼容层 1 和 6 是 HDR10，2 是 SDR，4 是 HLG。
 */
internal fun dynamicRange(videoRange: String?, type: String?, subType: String?): DynamicRange = when {
    type.equals("Hdr10", ignoreCase = true) -> DynamicRange.HDR10
    type.equals("Hdr10Plus", ignoreCase = true) -> DynamicRange.HDR10_PLUS
    type.equals("HyperLogGamma", ignoreCase = true) -> DynamicRange.HLG
    type.equals("DolbyVision", ignoreCase = true) -> when (subType?.lastOrNull()) {
        '1', '6' -> DynamicRange.DOLBY_VISION_HDR10
        '2' -> DynamicRange.DOLBY_VISION_SDR
        '4' -> DynamicRange.DOLBY_VISION_HLG
        else -> DynamicRange.DOLBY_VISION
    }
    videoRange.equals("SDR", ignoreCase = true) -> DynamicRange.SDR
    else -> DynamicRange.UNKNOWN
}

internal fun BaseItemDto.toMediaLibrary(baseUrl: String): MediaLibrary = MediaLibrary(
    id = id,
    name = name.orEmpty(),
    type = collectionType.toLibraryType(),
    image = image(baseUrl, id, IMAGE_PRIMARY, imageTags?.get(IMAGE_PRIMARY)),
)

/** 这类条目在搜索页上归到哪一类；搜索页不列的类型为 null。 */
internal fun String?.toSearchCategory(): SearchCategory? = when (this) {
    TYPE_MOVIE -> SearchCategory.MOVIES
    TYPE_SERIES -> SearchCategory.SERIES
    TYPE_EPISODE -> SearchCategory.EPISODES
    TYPE_VIDEO, "MusicVideo" -> SearchCategory.VIDEOS
    "BoxSet" -> SearchCategory.COLLECTIONS
    else -> null
}

internal fun String?.toMediaType(): MediaType = when (this) {
    TYPE_MOVIE -> MediaType.MOVIE
    TYPE_SERIES -> MediaType.SERIES
    TYPE_SEASON -> MediaType.SEASON
    TYPE_EPISODE -> MediaType.EPISODE
    TYPE_VIDEO, "MusicVideo", "Trailer" -> MediaType.VIDEO
    "Folder", "CollectionFolder", "BoxSet", "UserView" -> MediaType.FOLDER
    else -> MediaType.OTHER
}

internal fun String?.toLibraryType(): LibraryType = when (this?.lowercase()) {
    "movies" -> LibraryType.MOVIES
    "tvshows" -> LibraryType.TV_SHOWS
    "homevideos" -> LibraryType.HOME_VIDEOS
    "musicvideos" -> LibraryType.MUSIC_VIDEOS
    // 没有指定类型或者“混合内容”的库
    null, "", "mixed", "folders" -> LibraryType.MIXED
    "music" -> LibraryType.MUSIC
    "books" -> LibraryType.BOOKS
    "photos" -> LibraryType.PHOTOS
    "livetv" -> LibraryType.LIVE_TV
    "playlists" -> LibraryType.PLAYLISTS
    "boxsets" -> LibraryType.COLLECTIONS
    else -> LibraryType.OTHER
}

private const val IMAGE_PRIMARY = "Primary"
private const val IMAGE_THUMB = "Thumb"
private const val IMAGE_BACKDROP = "Backdrop"
private const val IMAGE_LOGO = "Logo"
private const val IMAGE_CHAPTER = "Chapter"

/** 竖版海报：单集用所属剧集的海报，季没有海报时也用剧集的。 */
private fun BaseItemDto.posterImage(baseUrl: String): ItemImage? {
    val own = image(baseUrl, id, IMAGE_PRIMARY, imageTags?.get(IMAGE_PRIMARY))
    val series = image(baseUrl, seriesId, IMAGE_PRIMARY, seriesPrimaryImageTag)
    return when (type) {
        // 单集自己的主图是 16:9 的截图，放进海报框会被裁得很厉害
        TYPE_EPISODE -> series
        TYPE_SEASON -> own ?: series
        else -> own
    }
}

/**
 * 横版缩略图，按顺序找第一张有的：
 * 自己的缩略图 → 单集的截图 → 自己的背景图 → 上级（剧集）的缩略图 → 上级的背景图。
 */
private fun BaseItemDto.thumbImage(baseUrl: String): ItemImage? =
    image(baseUrl, id, IMAGE_THUMB, imageTags?.get(IMAGE_THUMB))
        ?: image(baseUrl, id, IMAGE_PRIMARY, imageTags?.get(IMAGE_PRIMARY))
            .takeIf { type == TYPE_EPISODE || type == TYPE_VIDEO }
        ?: image(baseUrl, id, IMAGE_BACKDROP, backdropImageTags?.firstOrNull(), index = 0)
        ?: image(baseUrl, parentThumbItemId, IMAGE_THUMB, parentThumbImageTag)
        ?: image(baseUrl, parentBackdropItemId, IMAGE_BACKDROP, parentBackdropImageTags?.firstOrNull(), index = 0)

/** 背景图：自己的，没有时用上级（剧集）的。 */
private fun BaseItemDto.backdropImage(baseUrl: String): ItemImage? =
    image(baseUrl, id, IMAGE_BACKDROP, backdropImageTags?.firstOrNull(), index = 0)
        ?: image(baseUrl, parentBackdropItemId, IMAGE_BACKDROP, parentBackdropImageTags?.firstOrNull(), index = 0)

/** Emby 不提供模糊预览。 */
private fun image(baseUrl: String, itemId: String?, type: String, tag: String?, index: Int? = null): ItemImage? {
    if (itemId.isNullOrEmpty() || tag.isNullOrEmpty()) return null
    return ItemImage(url = imageUrl(baseUrl, itemId, type, tag, index), blurHash = null)
}

/** 图片地址，不带尺寸；图片加载层会按显示尺寸补上 maxWidth。 */
internal fun imageUrl(baseUrl: String, itemId: String, type: String, tag: String, index: Int? = null): String {
    val path = buildString {
        append(baseUrl.trimEnd('/'))
        append("/Items/").append(encode(itemId)).append("/Images/").append(type)
        if (index != null) append('/').append(index)
    }
    return "$path?tag=${encode(tag)}&quality=$IMAGE_QUALITY"
}

internal fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
