package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session

/** 正片，不是特别篇（第 0 季）。没有季号的当作正片。 */
internal val MediaItem.isRegular: Boolean get() = seasonNumber != 0

/** 按季号从小到大，没有季号的在最后。服务器列的顺序可能不一样，也可能有同样季号的两季。 */
private val SeasonOrder = compareBy(nullsLast<Int>()) { season: MediaItem -> season.seasonNumber }

/** 剧集 [seriesId] 的第一集正片，没有时为 null。 */
internal suspend fun MediaLibraryService.firstRegularEpisode(
    session: Session,
    seriesId: String,
): ServerResult<MediaItem?> = findRegularEpisode(session, seriesId, { true }) { it.firstOrNull() }

/**
 * [seriesId] 里排在 [position] 那一集之后的第一集正片，没有时为 null。[orItself] 为 true 时，集号和它一样的也算。
 * 不知道 [position] 是第几季第几集时找不到，也返回 null。
 */
internal suspend fun MediaLibraryService.regularEpisodeAfter(
    session: Session,
    seriesId: String,
    position: Rewatch,
    orItself: Boolean,
): ServerResult<MediaItem?> {
    val season = position.seasonNumber ?: return ServerResult.Success(null)
    return findRegularEpisode(session, seriesId, { (it.seasonNumber ?: Int.MAX_VALUE) >= season }) { episodes ->
        val index = episodes.indexOfFirst { it.id == position.episodeId }
        when {
            index >= 0 -> episodes.getOrNull(if (orItself) index else index + 1)
            else -> episodes.firstOrNull { it.isAfter(season, position.episodeNumber, orItself) }
        }
    }
}

private fun MediaItem.isAfter(season: Int, episode: Int?, orItself: Boolean): Boolean {
    val ownSeason = seasonNumber ?: return true
    if (ownSeason != season) return ownSeason > season
    // 没有集号的不知道在前在后，跳过这一季
    val own = episodeNumbers ?: return false
    return episode != null && (own.first > episode || (orItself && episode in own))
}

/** 按季号一季一季找，[pick] 从一季的正片里挑，挑到为止。 */
private suspend fun MediaLibraryService.findRegularEpisode(
    session: Session,
    seriesId: String,
    wanted: (season: MediaItem) -> Boolean,
    pick: (List<MediaItem>) -> MediaItem?,
): ServerResult<MediaItem?> {
    val seasons = when (val result = seasons(session, seriesId)) {
        is ServerResult.Success -> result.value.filter { it.isRegular && wanted(it) }.sortedWith(SeasonOrder)
        is ServerResult.Failure -> return result
    }
    for (season in seasons) {
        when (val result = episodes(session, seriesId, season.id)) {
            is ServerResult.Success -> pick(result.value.filter { it.isRegular })?.let {
                return ServerResult.Success(it)
            }
            is ServerResult.Failure -> return result
        }
    }
    return ServerResult.Success(null)
}
