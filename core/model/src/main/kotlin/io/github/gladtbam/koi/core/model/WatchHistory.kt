package io.github.gladtbam.koi.core.model

import java.time.Instant

/** 看过或看了一半的一部电影、一集。[lastPlayed] 是最后一次播放的时刻。 */
data class WatchedItem(val item: MediaItem, val lastPlayed: Instant)

/** 观看历史的一页，最近看的在前。[nextStart] 是下一页从第几项开始，没有更多时为 null。 */
data class WatchHistoryPage(val items: List<WatchedItem>, val nextStart: Int?) {
    companion object {
        /**
         * 从服务器按最后播放时间排好的 [items]（从第 [startIndex] 项起，请求了 [limit] 项）得到一页。
         *
         * 服务器会把从没放过的也排在后面，到第一个没有时间的就到头了。放过但没看过、也没有进度的不列：
         * 要么刚打开就退出了，要么后来标记成了没看过。
         */
        fun of(items: List<Pair<MediaItem, Instant?>>, startIndex: Int, limit: Int): WatchHistoryPage {
            val watched = items.mapNotNull { (item, time) -> time?.let { WatchedItem(item, it) } }
            val more = items.size >= limit && watched.size == items.size
            return WatchHistoryPage(
                items = watched.filter { it.item.played || it.item.resumePositionMillis != null }
                    .distinctBy { it.item.id },
                nextStart = if (more) startIndex + items.size else null,
            )
        }
    }
}
