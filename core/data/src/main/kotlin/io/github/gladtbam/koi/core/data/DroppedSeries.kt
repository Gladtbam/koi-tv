package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import kotlinx.serialization.Serializable

/** 不再追的一部剧，和移出“接下来”时列的是哪一集。 */
@Serializable
data class DroppedSeries(
    val seriesId: String,
    val episodeId: String,
    /** 季号和集号：服务器上换了文件，同一集的 ID 会变。 */
    val seasonNumber: Int?,
    val episodeNumber: Int?,
) {
    /** 服务器说接下来的还是那一集：移出以后没有再看过这部剧。 */
    fun isStillAt(episode: MediaItem): Boolean = episode.id == episodeId ||
        (episodeNumber != null && episode.seasonNumber == seasonNumber && episode.episodeNumber == episodeNumber)
}

/** 每个账号最多记这么多部不再追的剧，再多时忘掉最早移出的。首页要多向服务器要这么多集，才够去掉以后还能排满。 */
internal const val MAX_DROPPED_SERIES = 100

internal val DroppedSeriesSerializer =
    StoredJsonSerializer(
        StoredAccountLists.serializer(DroppedSeries.serializer()),
        StoredAccountLists(),
        "不再追的剧",
    )
