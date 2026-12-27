package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.WatchedItem
import java.time.Instant

/**
 * 把“继续观看”[resume] 和“接下来”[nextUp] 合成一行，最近看的在前。
 *
 * 时间从最近的观看历史 [history] 里找。“接下来”的那一集自己没放过，按同一部剧最近看过的一集算；
 * 正在重看的剧看得早、历史里已经没有了时，用 Koi 记的时间 [rewatched]（按剧的 ID）。
 * 都找不到的跟着自己那边的前一项。同一部剧看了一半的那集更新时，不再列它的下一集；历史里只有最近的一些，
 * 看了一半的那集不在里面、别的集在时，它是更早看的。
 *
 * “继续观看”自己的先后不变。“接下来”再按时间排一次：里面正在重看的剧（见 Rewatches）统一排在最前或最后，没有按时间排。
 */
internal fun mergeNextUp(
    resume: List<MediaItem>,
    nextUp: List<MediaItem>,
    history: List<WatchedItem>,
    rewatched: Map<String, Instant>,
): List<MediaItem> {
    val resumeIds = resume.mapTo(mutableSetOf()) { it.id }
    val times = history.associate { it.item.id to it.lastPlayed }
    val seriesTimes = history
        .filter { it.item.id !in resumeIds }
        .groupBy({ it.item.seriesId }, { it.lastPlayed })
        .mapValues { (_, played) -> played.max() }

    fun watchedAt(next: MediaItem): Instant? = seriesTimes[next.seriesId] ?: rewatched[next.seriesId]

    val following = nextUp.filter { next ->
        val watched = watchedAt(next)
        next.id !in resumeIds && resume.none { halfway ->
            halfway.seriesId != null && halfway.seriesId == next.seriesId &&
                (watched == null || times[halfway.id]?.isBefore(watched) == false)
        }
    }

    val first = ArrayDeque(resume.withTimes { times[it.id] })
    val second = ArrayDeque(following.withTimes(::watchedAt).sortedByDescending { it.second })
    return buildList {
        while (first.isNotEmpty() && second.isNotEmpty()) {
            add((if (first.first().second >= second.first().second) first else second).removeFirst().first)
        }
        first.mapTo(this) { it.first }
        second.mapTo(this) { it.first }
    }
}

/** 找不到时间的和前一项一样，最前面的几项和第一个找得到的一样。 */
private fun List<MediaItem>.withTimes(timeOf: (MediaItem) -> Instant?): List<Pair<MediaItem, Instant>> {
    var last = firstNotNullOfOrNull(timeOf) ?: Instant.MIN
    return map { item ->
        last = timeOf(item) ?: last
        item to last
    }
}
