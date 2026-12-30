package io.github.gladtbam.koi.feature.detail

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.ui.durationText
import io.github.gladtbam.koi.core.ui.joinWithDot

/** 这部剧还剩多少没看。正片夹着的特别篇不算，和服务器数的一样。 */
data class EpisodesLeft(
    /** 选中的这一季还剩几集。 */
    val inSeason: Int,
    /** 这几集一共还要看多久，看了一半的只算剩下的；单集还没读到，或者有的不知道片长时为 null。 */
    val seasonMillis: Long?,
    /** 正片一共还剩几集；除了这一季没有别的可看，或者服务器没说时为 null。 */
    val inSeries: Int?,
)

/** 这一季还没看的集数，服务器没说时为 null。 */
internal val MediaItem.episodesLeft: Int? get() = if (played) 0 else unplayedCount

/** 都看完了，或者不知道时为 null。[seasons] 是有文件的季，[episodes] 是选中的 [selectedSeasonId] 这一季的单集。 */
internal fun episodesLeft(seasons: List<MediaItem>, selectedSeasonId: String?, episodes: EpisodeList): EpisodesLeft? {
    val selected = seasons.firstOrNull { it.id == selectedSeasonId }
    // 单集读到了就自己数：刚标记过看没看时，它和下面显示的那一排总是一致的
    val unwatched = (episodes as? EpisodeList.Loaded)?.items.takeIf { selected != null }
        ?.filter { !it.played && (it.seasonNumber == null || it.seasonNumber == selected?.seasonNumber) }
    val inSeason = unwatched?.size ?: selected?.episodesLeft ?: 0
    val regular = seasons.filter { it.seasonNumber != 0 }
    val inSeries = regular.fold(0 as Int?) { sum, season ->
        val left = if (season == selected) inSeason else season.episodesLeft
        if (sum == null || left == null) null else sum + left
    }
    val inOthers = inSeries?.let { if (selected in regular) it - inSeason else it } ?: 0
    if (inSeason == 0 && inOthers == 0) return null
    val durations = unwatched.orEmpty().map { episode ->
        episode.runTimeMillis?.let { (it - (episode.resumePositionMillis ?: 0)).coerceAtLeast(0) }
    }
    return EpisodesLeft(
        inSeason = inSeason,
        seasonMillis = durations.takeIf { it.isNotEmpty() && null !in it }?.sumOf { it ?: 0 },
        inSeries = inSeries.takeIf { inOthers > 0 },
    )
}

/** 大约多久：一小时以上的按十分钟取整，免得“约”后面跟着几小时零三分。 */
internal fun roughly(millis: Long): Long {
    if (millis < HOUR_MS) return millis
    return (millis + TEN_MINUTES_MS / 2) / TEN_MINUTES_MS * TEN_MINUTES_MS
}

private const val TEN_MINUTES_MS = 600_000L
private const val HOUR_MS = 3_600_000L

/** 比如“还有 6 集未看，约 2 小时 20 分钟”。[namesSeason] 是页面上有好几季可选，要说明是哪一季的。 */
@Composable
internal fun episodesLeftText(left: EpisodesLeft, namesSeason: Boolean): String {
    val season = left.inSeason.takeIf { it > 0 }?.let { count ->
        val text = pluralStringResource(
            if (namesSeason) R.plurals.detail_left_in_season else R.plurals.detail_left,
            count,
            count,
        )
        left.seasonMillis?.let { stringResource(R.string.detail_left_time, text, durationText(roughly(it))) } ?: text
    }
    val series = left.inSeries?.let { pluralStringResource(R.plurals.detail_left_in_series, it, it) }
    return joinWithDot(listOfNotNull(season, series))
}
