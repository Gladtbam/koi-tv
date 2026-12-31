package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session

/** 正片，不是特别篇（第 0 季）。没有季号的当作正片。 */
internal val MediaItem.isRegular: Boolean get() = seasonNumber != 0

/** 一集在剧里的位置。[episodeId] 在服务器上找不到时（换了文件）按季号和集号找。 */
data class EpisodePosition(val episodeId: String, val seasonNumber: Int?, val episodeNumber: Int?)

/** 按季号从小到大，没有季号的在最后。服务器列的顺序可能不一样，也可能有同样季号的两季，见 [findRegularEpisode]。 */
private val SeasonOrder = compareBy(nullsLast<Int>()) { season: MediaItem -> season.seasonNumber }

/** 剧集 [seriesId] 的第一集正片，没有时为 null。 */
internal suspend fun MediaLibraryService.firstRegularEpisode(
    session: Session,
    seriesId: String,
): ServerResult<MediaItem?> = findRegularEpisode(session, seriesId, null, { true }) { it.firstOrNull() }

/** [seriesId] 里 [position] 那一集之后的第一集正片，没有时为 null。后面就是正片时只问服务器一次。 */
suspend fun MediaLibraryService.nextRegularEpisode(
    session: Session,
    seriesId: String,
    position: EpisodePosition,
): ServerResult<MediaItem?> {
    val next = nextEpisode(session, seriesId, position.episodeId)
    return when {
        next.isRegularOrBroken() -> next
        // 后面是特别篇，或者服务器说没有了：Emby 只往后看几集，中间缺得多时也会说没有，按季再找一遍
        else -> regularEpisodeAfter(session, seriesId, position, orItself = false)
    }
}

/** [seriesId] 里 [position] 那一集之前的最后一集正片，没有时为 null。 */
suspend fun MediaLibraryService.previousRegularEpisode(
    session: Session,
    seriesId: String,
    position: EpisodePosition,
): ServerResult<MediaItem?> {
    val previous = previousEpisode(session, seriesId, position.episodeId)
    if (previous.isRegularOrBroken()) return previous
    val season = position.seasonNumber ?: return ServerResult.Success(null)
    return findRegularEpisode(
        session,
        seriesId,
        position.episodeId,
        { (it.seasonNumber ?: Int.MAX_VALUE) <= season },
        true,
    ) {
        val index = it.indexOfFirst { episode -> episode.id == position.episodeId }
        when {
            index >= 0 -> it.getOrNull(index - 1)
            else -> it.lastOrNull { episode -> episode.isBefore(season, position.episodeNumber) }
        }
    }
}

/** 问到的就是正片，或者连不上服务器：都不用再按季找。 */
private fun ServerResult<MediaItem?>.isRegularOrBroken() = when (this) {
    is ServerResult.Success -> value?.isRegular == true
    is ServerResult.Failure -> error != ServerError.ITEM_NOT_FOUND
}

/**
 * [seriesId] 里排在 [position] 那一集之后的第一集正片，没有时为 null。[orItself] 为 true 时，集号和它一样的也算。
 * 不知道 [position] 是第几季第几集时找不到，也返回 null。
 */
internal suspend fun MediaLibraryService.regularEpisodeAfter(
    session: Session,
    seriesId: String,
    position: EpisodePosition,
    orItself: Boolean,
): ServerResult<MediaItem?> {
    val season = position.seasonNumber ?: return ServerResult.Success(null)
    return findRegularEpisode(session, seriesId, position.episodeId, {
        (it.seasonNumber ?: Int.MAX_VALUE) >= season
    }) { episodes ->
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

private fun MediaItem.isBefore(season: Int, episode: Int?): Boolean {
    val ownSeason = seasonNumber ?: return false
    if (ownSeason != season) return ownSeason < season
    val own = episodeNumbers ?: return false
    return episode != null && own.last < episode
}

/**
 * 按季号一季一季找，[backwards] 时从大到小；[pick] 从一季的正片里挑，挑到为止。
 * 同样季号的有两季时，从 [episodeId] 所在的那一季找起：另一季里也有这个集号，按集号会找错。
 */
private suspend fun MediaLibraryService.findRegularEpisode(
    session: Session,
    seriesId: String,
    episodeId: String?,
    wanted: (season: MediaItem) -> Boolean,
    backwards: Boolean = false,
    pick: (List<MediaItem>) -> MediaItem?,
): ServerResult<MediaItem?> {
    val seasons = when (val result = seasons(session, seriesId)) {
        is ServerResult.Success ->
            result.value.filter { it.isRegular && wanted(it) }.sortedWith(SeasonOrder)
                .let { if (backwards) it.reversed() else it }
        is ServerResult.Failure -> return result
    }
    for (sameNumber in seasons.groupBy { it.seasonNumber }.values) {
        val lists = sameNumber.map { season ->
            when (val result = episodes(session, seriesId, season.id)) {
                is ServerResult.Success -> result.value.filter { it.isRegular }
                is ServerResult.Failure -> return result
            }
        }
        val own = lists.indexOfFirst { list -> list.any { it.id == episodeId } }
        val found = if (own < 0) {
            lists.firstNotNullOfOrNull(pick)
        } else {
            pick(lists[own]) ?: lists.drop(own + 1)
                .firstNotNullOfOrNull { if (backwards) it.lastOrNull() else it.firstOrNull() }
        }
        found?.let { return ServerResult.Success(it) }
    }
    return ServerResult.Success(null)
}
