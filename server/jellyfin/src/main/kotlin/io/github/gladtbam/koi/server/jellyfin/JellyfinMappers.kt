package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaType
import java.util.UUID
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType

/** 服务器重新编码图片时的 JPEG 质量。 */
private const val IMAGE_QUALITY = 90

/** Jellyfin 的时长单位是 100 纳秒。 */
private const val TICKS_PER_MILLISECOND = 10_000L

internal fun BaseItemDto.toMediaItem(baseUrl: String): MediaItem {
    val userData = userData
    val position = userData?.playbackPositionTicks ?: 0L
    return MediaItem(
        id = id.toString(),
        type = type.toMediaType(),
        name = name.orEmpty(),
        seriesName = seriesName,
        seasonNumber = parentIndexNumber.takeIf { type == BaseItemKind.EPISODE },
        episodeNumber = indexNumber.takeIf { type == BaseItemKind.EPISODE },
        productionYear = productionYear,
        runTimeMillis = runTimeTicks?.div(TICKS_PER_MILLISECOND),
        progress = userData?.playedPercentage
            ?.takeIf { position > 0 }
            ?.let { (it / 100).toFloat().coerceIn(0f, 1f) },
        played = userData?.played == true,
        unplayedCount = userData?.unplayedItemCount?.takeIf { type == BaseItemKind.SERIES || type == BaseItemKind.SEASON },
        poster = posterImage(baseUrl),
        thumb = thumbImage(baseUrl),
    )
}

internal fun BaseItemDto.toMediaLibrary(baseUrl: String): MediaLibrary = MediaLibrary(
    id = id.toString(),
    name = name.orEmpty(),
    type = collectionType.toLibraryType(),
    image = image(baseUrl, id, ImageType.PRIMARY, imageTags?.get(ImageType.PRIMARY)),
)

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

/** 竖版海报：单集用所属剧集的海报，季没有海报时也用剧集的。 */
private fun BaseItemDto.posterImage(baseUrl: String): ItemImage? {
    val own = image(baseUrl, id, ImageType.PRIMARY, imageTags?.get(ImageType.PRIMARY))
    val series = image(baseUrl, seriesId, ImageType.PRIMARY, seriesPrimaryImageTag)
    return when (type) {
        // 单集自己的主图是 16:9 的截图，放进海报框会被裁得很厉害
        BaseItemKind.EPISODE -> series
        BaseItemKind.SEASON -> own ?: series
        else -> own
    }
}

/**
 * 横版缩略图，按顺序找第一张有的：
 * 自己的缩略图 → 单集的截图 → 自己的背景图 → 上级（剧集）的缩略图 → 上级的背景图。
 */
private fun BaseItemDto.thumbImage(baseUrl: String): ItemImage? =
    image(baseUrl, id, ImageType.THUMB, imageTags?.get(ImageType.THUMB))
        ?: image(baseUrl, id, ImageType.PRIMARY, imageTags?.get(ImageType.PRIMARY))
            .takeIf { type == BaseItemKind.EPISODE || type == BaseItemKind.VIDEO }
        ?: image(baseUrl, id, ImageType.BACKDROP, backdropImageTags?.firstOrNull(), index = 0)
        ?: image(baseUrl, parentThumbItemId, ImageType.THUMB, parentThumbImageTag)
        ?: image(baseUrl, parentBackdropItemId, ImageType.BACKDROP, parentBackdropImageTags?.firstOrNull(), index = 0)

/** 条目的模糊预览按图片类型和标签查找，上级的图片也在同一张表里。 */
private fun BaseItemDto.image(
    baseUrl: String,
    itemId: UUID?,
    type: ImageType,
    tag: String?,
    index: Int? = null,
): ItemImage? {
    if (itemId == null || tag == null) return null
    return ItemImage(
        url = imageUrl(baseUrl, itemId, type, tag, index),
        blurHash = imageBlurHashes?.get(type)?.get(tag),
    )
}

/** 图片地址，不带尺寸；图片加载层会按显示尺寸补上 maxWidth。 */
internal fun imageUrl(baseUrl: String, itemId: UUID, type: ImageType, tag: String, index: Int? = null): String {
    val path = buildString {
        append(baseUrl.trimEnd('/'))
        append("/Items/").append(itemId).append("/Images/").append(type.serialName)
        if (index != null) append('/').append(index)
    }
    return "$path?tag=$tag&quality=$IMAGE_QUALITY"
}
