package io.github.gladtbam.koi.core.model

import java.time.LocalDate

/**
 * 服务器从剧集资料里知道、媒体库里没有文件的一集，见 [MediaLibraryService.missingEpisodes]。
 *
 * [item] 不能播放，也打不开详情。它的 ID 只用来在页面上区分各集：Emby 不给没有文件的单集分配 ID，是 Koi 自己拼的。
 */
data class MissingEpisode(
    val item: MediaItem,
    /** 所在的季的名称。整季都没有文件时，服务器的季列表里没有这一季，只能从这里知道。 */
    val seasonName: String?,
    /** 首播日期，用 [toCalendarDate] 从服务器记的时刻还原。 */
    val airDate: LocalDate?,
) {
    /** 到 [today] 还没播出。没有首播日期的不知道播没播，当作播了。 */
    fun isUnaired(today: LocalDate): Boolean = airDate != null && airDate > today
}
