package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import java.net.URLEncoder

/** 卡片上可能用到的图片，按服务器上的位置分。 */
enum class CardImage {
    PRIMARY,
    THUMB,
    BACKDROP,
    LOGO,
    PARENT_LOGO,

    /** 所属剧集的海报。 */
    SERIES_PRIMARY,

    /** 上级（剧集）的缩略图和背景图。 */
    PARENT_THUMB,
    PARENT_BACKDROP,
}

/**
 * 服务器给的一个条目换成 Koi 的 [MediaItem]。Jellyfin 和 Emby 的字段一样，取舍的规则也一样。
 *
 * [screenshotPrimary] 表示这类条目自己的主图是 16:9 的截图，可以当横版缩略图。
 * [image] 按需要取图片，没有时返回 null。
 */
fun mediaItem(
    id: String,
    type: MediaType,
    name: String?,
    originalTitle: String?,
    seriesId: String?,
    seriesName: String?,
    seasonId: String?,
    indexNumber: Int?,
    indexNumberEnd: Int?,
    parentIndexNumber: Int?,
    productionYear: Int?,
    runTimeTicks: Long?,
    partCount: Int?,
    communityRating: Float?,
    recursiveItemCount: Int?,
    status: String?,
    overview: String?,
    playbackPositionTicks: Long?,
    playedPercentage: Double?,
    played: Boolean?,
    favorite: Boolean?,
    unplayedItemCount: Int?,
    screenshotPrimary: Boolean,
    image: (CardImage) -> ItemImage?,
): MediaItem {
    val position = playbackPositionTicks ?: 0L
    val isEpisode = type == MediaType.EPISODE
    return MediaItem(
        id = id,
        type = type,
        name = name.orEmpty(),
        originalTitle = originalTitle?.takeIf {
            (type == MediaType.MOVIE || type == MediaType.SERIES) && it.isNotBlank() && it != name
        },
        seriesId = seriesId,
        seriesName = seriesName,
        seasonId = seasonId.takeIf { isEpisode },
        seasonNumber = when (type) {
            MediaType.EPISODE -> parentIndexNumber
            MediaType.SEASON -> indexNumber
            else -> null
        },
        episodeNumber = indexNumber.takeIf { isEpisode },
        // 只有一集时服务器有的不给，有的给一样的
        lastEpisodeNumber = indexNumberEnd?.takeIf { isEpisode && indexNumber != null && it > indexNumber },
        productionYear = productionYear,
        runTimeMillis = runTimeTicks?.div(TICKS_PER_MILLISECOND),
        inParts = (partCount ?: 1) > 1,
        communityRating = communityRating?.takeIf { it > 0 },
        episodeCount = recursiveItemCount?.takeIf { type == MediaType.SERIES && it > 0 },
        continuing = type == MediaType.SERIES && isContinuing(status),
        overview = overview?.takeIf { it.isNotBlank() },
        progress = playedPercentage?.takeIf { position > 0 }?.let { (it / 100).toFloat().coerceIn(0f, 1f) },
        resumePositionMillis = (position / TICKS_PER_MILLISECOND).takeIf { it > 0 },
        played = played == true && !(type.holdsOthers && ((unplayedItemCount ?: 0) > 0 || recursiveItemCount == 0)),
        favorite = favorite == true,
        unplayedCount = unplayedItemCount?.takeIf { type == MediaType.SERIES || type == MediaType.SEASON },
        poster = when (type) {
            // 单集自己的主图是 16:9 的截图，放进海报框会被裁得很厉害，用所属剧集的海报
            MediaType.EPISODE -> image(CardImage.SERIES_PRIMARY)
            MediaType.SEASON -> image(CardImage.PRIMARY) ?: image(CardImage.SERIES_PRIMARY)
            else -> image(CardImage.PRIMARY)
        },
        // 自己的缩略图 → 截图 → 自己的背景图 → 上级（剧集）的缩略图 → 上级的背景图
        thumb = image(CardImage.THUMB)
            ?: (if (screenshotPrimary) image(CardImage.PRIMARY) else null)
            ?: image(CardImage.BACKDROP)
            ?: image(CardImage.PARENT_THUMB)
            ?: image(CardImage.PARENT_BACKDROP),
        backdrop = backdropOf(image),
        logo = when (type) {
            MediaType.MOVIE, MediaType.SERIES -> image(CardImage.LOGO)
            MediaType.EPISODE -> image(CardImage.PARENT_LOGO)
            else -> null
        },
    )
}

/** 一集都没有的季和文件夹，服务器也标着看过。 */
private val MediaType.holdsOthers: Boolean
    get() = this == MediaType.SERIES || this == MediaType.SEASON || this == MediaType.FOLDER

/** 背景图：自己的，没有时用上级（剧集）的。 */
fun backdropOf(image: (CardImage) -> ItemImage?): ItemImage? =
    image(CardImage.BACKDROP) ?: image(CardImage.PARENT_BACKDROP)

/** 服务器重新编码图片时的 JPEG 质量。 */
private const val IMAGE_QUALITY = 90

/** 图片地址，不带尺寸；图片加载层会按显示尺寸补上 maxWidth。[type] 是服务器的叫法，比如 Primary。 */
fun imageUrl(baseUrl: String, itemId: String, type: String, tag: String, index: Int? = null): String {
    val path = buildString {
        append(baseUrl.trimEnd('/'))
        append("/Items/").append(urlEncode(itemId)).append("/Images/").append(type)
        if (index != null) append('/').append(index)
    }
    return "$path?tag=${urlEncode(tag)}&quality=$IMAGE_QUALITY"
}

fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")

/** 服务器给的剧集状态 [status] 是不是还在连载。 */
fun isContinuing(status: String?): Boolean = status.equals("Continuing", ignoreCase = true)
