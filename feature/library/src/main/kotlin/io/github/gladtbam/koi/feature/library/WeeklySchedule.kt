package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 每个星期的 [day] 这一天更新的剧。 */
data class WeeklyDay(val day: DayOfWeek, val series: List<WeeklySeries>)

/** 正在更新的一部剧，媒体库里最新的一集是 [newest]。 */
data class WeeklySeries(val series: MediaItem, val newest: UpcomingEpisode)

/** 最新的一集是多少天以前播的，还算正在更新：停播一两周（比如过年）的还列着。 */
internal const val UPDATING_DAYS = 21L

/** 看最新一集之前的多少天，来算星期几更新。 */
internal const val RHYTHM_DAYS = 28L

/**
 * 从最近播出的 [episodes] 算出连载中的剧 [ongoing] 各在星期几更新，从 [today] 这天排起，没有更新的那几天不列。
 *
 * 不用 Jellyfin 记的星期几：它是电视台的，流媒体上常常早几天；Emby 也没有这一项。
 */
internal fun weeklySchedule(
    episodes: List<UpcomingEpisode>,
    ongoing: List<MediaItem>,
    today: LocalDate,
): List<WeeklyDay> {
    // 特别篇不按星期播
    val aired = episodes.filter { it.item.seasonNumber != 0 }.groupBy { it.item.seriesId }
    val updating = ongoing.mapNotNull { series ->
        val own = aired[series.id] ?: return@mapNotNull null
        val newest = own.maxWith(
            compareBy({ it.airDate }, { it.item.seasonNumber ?: 0 }, { it.item.episodeNumber ?: 0 }),
        )
        if (newest.airDate < today.minusDays(UPDATING_DAYS)) return@mapNotNull null
        WeeklySeries(series, newest) to weekdaysOf(own.map { it.airDate })
    }
    return (0L until DayOfWeek.entries.size).map { today.plusDays(it).dayOfWeek }.mapNotNull { day ->
        updating.filter { (_, days) -> day in days }
            .map { (series, _) -> series }
            // 这一周已经更新了的在前；日期一样的照 [ongoing] 的顺序
            .sortedByDescending { it.newest.airDate }
            .ifEmpty { null }
            ?.let { WeeklyDay(day, it) }
    }
}

/**
 * 在 [dates] 这些天播过的剧是星期几更新的。偶尔有一集提前或者推迟，不算；改了播出日的只算新的那天；
 * 每天都播的每天都算。只播过一两集、看不出规律时，就是最新一集的那天。
 */
private fun weekdaysOf(dates: List<LocalDate>): Set<DayOfWeek> {
    val newest = dates.max()
    fun age(date: LocalDate) = ChronoUnit.DAYS.between(date, newest)
    val regular = dates.distinct().filter { age(it) <= RHYTHM_DAYS }.groupBy { it.dayOfWeek }
        .filterValues { same -> same.size > 1 && same.minOf(::age) <= RECENT_DAYS }
    return regular.keys.ifEmpty { setOf(newest.dayOfWeek) }
}

/** 一星期多两天：这天上个星期还播过，才算还在这天更新。 */
private const val RECENT_DAYS = 9L
