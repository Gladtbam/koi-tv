package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MissingEpisode

/**
 * 一部剧里没有文件的单集，按季分好，设置里打开了“显示缺失的单集”才读。
 *
 * 和有文件的单集分开放：主按钮、标记看过这些只认 [EpisodeList.Loaded]，不会把缺失的算进去。
 */
data class MissingEpisodes(
    /** 一集文件都没有的季，服务器的季列表里没有它们。ID 只用来在页面上选中它，不能拿去请求服务器。 */
    val seasons: List<MediaItem> = emptyList(),
    private val bySeason: Map<String, List<MissingEpisode>> = emptyMap(),
) {
    fun inSeason(seasonId: String?): List<MissingEpisode> = bySeason[seasonId].orEmpty()

    /** 选季那一行列出的季：有文件的 [real] 和只有缺失单集的，按季号排，特别篇在最后。 */
    fun seasonsWith(real: List<MediaItem>): List<MediaItem> {
        if (seasons.isEmpty()) return real
        // 按季号插进去，不整个重排：服务器给的顺序不一定按季号
        val result = real.toMutableList()
        seasons.forEach { season ->
            val order = season.chipOrder()
            val index = result.indexOfFirst { it.chipOrder() > order }
            result.add(if (index < 0) result.size else index, season)
        }
        return result
    }

    companion object {
        /** 把 [episodes] 分到 [seasons]（有文件的季）里，分不进去的按季号另外列成一季；没有季号的不知道放哪，不显示。 */
        fun of(episodes: List<MissingEpisode>, seasons: List<MediaItem>): MissingEpisodes {
            if (episodes.isEmpty()) return MissingEpisodes()
            val ids = seasons.mapTo(mutableSetOf()) { it.id }
            val idByNumber = seasons.filter { it.seasonNumber != null }.associate { it.seasonNumber to it.id }
            val grouped = episodes.groupBy { episode ->
                val item = episode.item
                item.seasonId?.takeIf { it in ids } ?: idByNumber[item.seasonNumber]
                    ?: item.seasonNumber?.let { "$MISSING_SEASON$it" }
            }
            val missingSeasons = grouped.keys.filterNotNull().filter { it !in ids }.map { id ->
                val first = grouped.getValue(id).first()
                MediaItem(
                    id = id,
                    type = MediaType.SEASON,
                    name = grouped.getValue(id).firstNotNullOfOrNull { it.seasonName }.orEmpty(),
                    seriesId = first.item.seriesId,
                    seasonNumber = first.item.seasonNumber,
                )
            }
            return MissingEpisodes(
                seasons = missingSeasons.sortedBy { it.chipOrder() },
                bySeason = buildMap { grouped.forEach { (id, group) -> if (id != null) put(id, group) } },
            )
        }

        private const val MISSING_SEASON = "missing/"

        /** 特别篇（第 0 季）和没有季号的排在最后。 */
        private fun MediaItem.chipOrder(): Int = seasonNumber?.takeIf { it > 0 } ?: Int.MAX_VALUE
    }
}

/** 单集那一排里的一张卡片；[missing] 不为 null 时是没有文件的一集。 */
internal data class EpisodeEntry(val item: MediaItem, val missing: MissingEpisode? = null)

/**
 * 把一季里缺失的集 [missing] 插进有文件的 [episodes]，放在集号该在的位置；没有集号的放在最后。
 *
 * 两个列表是分开读的：刚入库的一集可能两边都有，这时只留有文件的。
 */
internal fun episodeEntries(episodes: List<MediaItem>, missing: List<MissingEpisode>): List<EpisodeEntry> {
    if (missing.isEmpty()) return episodes.map { EpisodeEntry(it) }
    val ids = episodes.mapTo(mutableSetOf()) { it.id }
    // 一个文件里有两集时，后一集不算缺失
    val numbers =
        episodes.flatMapTo(mutableSetOf()) { episode ->
            episode.episodeNumbers?.map { episode.seasonNumber to it }.orEmpty()
        }
    val waiting = ArrayDeque(
        missing
            .filter { it.item.id !in ids && (it.item.seasonNumber to it.item.episodeNumber) !in numbers }
            .sortedWith(compareBy(nullsLast<Int>()) { it.item.episodeNumber }),
    )
    return buildList {
        episodes.forEach { episode ->
            val number = episode.episodeNumber
            // 夹在正片里的特别篇有自己的集号，不拿来比
            while (number != null && waiting.firstOrNull()?.item?.isBefore(episode.seasonNumber, number) == true) {
                add(waiting.removeFirst().toEntry())
            }
            add(EpisodeEntry(episode))
        }
        waiting.forEach { add(it.toEntry()) }
    }
}

private fun MediaItem.isBefore(season: Int?, number: Int): Boolean =
    seasonNumber == season && episodeNumber.let { it != null && it < number }

private fun MissingEpisode.toEntry() = EpisodeEntry(item, missing = this)
