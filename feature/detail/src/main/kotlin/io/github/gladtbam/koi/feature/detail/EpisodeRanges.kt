package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.model.MediaItem

/** 一段集数。[firstIndex] 是第一集在单集列表里的位置，[first] 和 [last] 是集号。 */
internal data class EpisodeRange(val first: Int, val last: Int, val firstIndex: Int)

/**
 * 集数多的一季按集号分段，用来快速跳到后面的集。
 *
 * 用服务器给的集号，有的季从几百集开始；混在里面的特别篇不算。集号不全或者顺序乱时，按在列表里排第几来算。
 * 缺失的集不算在段里，但显示着的按集号跳得到。
 */
internal class EpisodeRanges(entries: List<EpisodeEntry>) {

    private val playable = entries.withIndex().filter { it.value.missing == null }
    private val seasonNumbers: List<Int?>? = seasonNumbers(playable.map { it.value.item })

    /** 每一集的集号，特别篇和缺失的集是 null。 */
    private val numbers: List<Int?> = arrayOfNulls<Int>(entries.size).also { numbers ->
        playable.forEachIndexed { position, (index, _) ->
            numbers[index] = if (seasonNumbers != null) seasonNumbers[position] else position + 1
        }
    }.toList()

    /** 一个文件里有几集的，它在列表里的位置和最后一集的集号。 */
    private val lastNumbers: Map<Int, Int> = buildMap {
        if (seasonNumbers == null) return@buildMap
        numbers.forEachIndexed { index, number ->
            if (number != null) entries[index].item.lastEpisodeNumber?.let { put(index, it) }
        }
    }

    /** 缺失的集的集号和它在列表里的位置。按排第几来算时没有集号可用，跳不到它们。 */
    private val missingNumbers: Map<Int, Int> = buildMap {
        if (seasonNumbers == null) return@buildMap
        entries.forEachIndexed { index, entry ->
            val number = entry.missing?.item?.episodeNumber ?: return@forEachIndexed
            putIfAbsent(number, index)
        }
    }

    /** 不到两段时为空，不用显示。 */
    val ranges: List<EpisodeRange> = split()

    /** 最大的集号有几位，输入时最多输这么多位。 */
    val maxDigits: Int =
        ((numbers.filterNotNull() + lastNumbers.values + missingNumbers.keys).maxOrNull() ?: 0).toString().length

    val first: Int get() = ranges.first().first
    val last: Int get() = ranges.last().last

    /** 集号是 [number] 的那一集在列表里的位置，和别的集在同一个文件里的也算；没有时是 null。 */
    fun indexOf(number: Int): Int? = numbers.indexOf(number).takeIf { it >= 0 }
        ?: lastNumbers.entries.firstOrNull { (index, last) -> number in checkNotNull(numbers[index])..last }?.key
        ?: missingNumbers[number]

    /** 列表里第 [index] 集在哪一段。特别篇算在它前面那一段里。 */
    fun rangeAt(index: Int): EpisodeRange? = ranges.lastOrNull { it.firstIndex <= index } ?: ranges.firstOrNull()

    private fun split(): List<EpisodeRange> {
        val count = numbers.count { it != null }
        if (count <= SMALL_RANGE) return emptyList()
        val size = when {
            count <= SMALL_RANGE * MAX_RANGES -> SMALL_RANGE
            count <= MEDIUM_RANGE * MAX_RANGES -> MEDIUM_RANGE
            else -> LARGE_RANGE
        }
        // 每一段都从整数开始：1–30、31–60，从 892 集开始的季是 892–900、901–930
        return numbers.withIndex()
            .filter { it.value != null }
            .groupBy { (_, number) -> Math.floorDiv(checkNotNull(number) - 1, size) }
            .values
            .map { group ->
                EpisodeRange(
                    first = checkNotNull(group.first().value),
                    last = group.last().let { lastNumbers[it.index] ?: checkNotNull(it.value) },
                    firstIndex = group.first().index,
                )
            }
            .takeIf { it.size > 1 }
            .orEmpty()
    }

    private companion object {
        const val SMALL_RANGE = 30
        const val MEDIUM_RANGE = 50
        const val LARGE_RANGE = 100
        const val MAX_RANGES = 10

        fun seasonNumbers(episodes: List<MediaItem>): List<Int?>? {
            val season = episodes.groupingBy { it.seasonNumber }.eachCount().maxByOrNull { it.value }?.key
            val numbers =
                episodes.map { episode ->
                    if (episode.seasonNumber == season) episode.episodeNumber ?: return null else null
                }
            val inOrder = numbers.filterNotNull().zipWithNext().all { (previous, next) -> previous <= next }
            return numbers.takeIf { inOrder }
        }
    }
}
