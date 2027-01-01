package io.github.gladtbam.koi.core.model

import java.time.LocalDate

/** 播出日历里的一集。即将播出的是服务器从元数据里知道的，文件多半还没有。 */
data class UpcomingEpisode(
    val item: MediaItem,
    /** 首播日期，用 [toCalendarDate] 从服务器记的时刻还原。 */
    val airDate: LocalDate,
    /** 媒体库里已经有这一集的文件，可以打开。 */
    val available: Boolean,
) {
    /** 在列表里标识这一集。Emby 不给还没有文件的单集分配 ID，这时 [item] 的 ID 是空的，用剧、季号、集号和日期代替。 */
    val key: String
        get() = item.id.ifEmpty { "${item.seriesId}/${item.seasonNumber}/${item.episodeNumber}/$airDate" }

    /** 按下时打开的条目：文件还没有的这一集打不开，打开整部剧。 */
    val targetId: String? get() = if (available) item.id else item.seriesId
}
