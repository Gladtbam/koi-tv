package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.model.MediaItem

/** 正在重看这部剧，见 [io.github.gladtbam.koi.core.data.Rewatches]。 */
data class RewatchState(
    /** 接下来重看的一集；这次没读到时为 null，主按钮照平常的显示。 */
    val next: MediaItem?,
)

/** 正片只剩这么几集没看时也能重看：自己从头看起时服务器会把第一集改回没看过，追更的剧也常差最新的一两集。 */
private const val NEARLY_WATCHED = 3

/**
 * 这部剧的正片是不是看过一遍了，可以重看。特别篇不管看没看。
 *
 * [episodes] 是选中的那一季的单集。总共只有几集的剧，没看的不到 [NEARLY_WATCHED] 集不等于看过了，要看过的比没看的多才算。
 */
internal fun isWatchedOnce(seasons: List<MediaItem>, episodes: EpisodeList): Boolean {
    val regular = seasons.filter { it.seasonNumber != 0 }
    if (regular.isEmpty()) return false
    // 服务器没给还剩几集时不知道，当作没看完
    val left = regular.sumOf { season -> if (season.played) 0 else season.unplayedCount ?: return false }
    if (left == 0) return true
    if (left > NEARLY_WATCHED) return false
    if (regular.any { it.played }) return true
    val loaded = (episodes as? EpisodeList.Loaded)?.items.orEmpty().filter { it.seasonNumber != 0 }
    return loaded.count { it.played } > left
}
