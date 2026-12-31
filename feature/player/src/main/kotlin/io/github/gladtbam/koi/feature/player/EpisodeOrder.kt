package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.EpisodePosition
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.nextRegularEpisode
import io.github.gladtbam.koi.core.data.previousRegularEpisode
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.flow.first

/**
 * 一集的前后是哪一集，会跨季。服务器把特别篇排在正片中间；设置里选了跳过特别篇时，正片的前后只算正片。
 * 正在看的就是特别篇时照服务器的顺序：是自己选来看的，后面的特别篇接着放。
 */
internal class EpisodeOrder(
    private val library: MediaLibraryService,
    private val settings: PlaybackSettingsRepository,
) {
    /** 分段的单集按整集算。后面没有了时为 null。 */
    suspend fun next(session: Session, seriesId: String, episode: MediaItem): ServerResult<MediaItem?> =
        if (skipsFrom(episode)) {
            // 一个文件里有几集时，后面从最后一集算起
            library.nextRegularEpisode(session, seriesId, episode.position(episode.episodeNumbers?.last))
        } else {
            library.nextEpisode(session, seriesId, episode.serverId)
        }

    /** 前面没有了时为 null。 */
    suspend fun previous(session: Session, seriesId: String, episode: MediaItem): ServerResult<MediaItem?> =
        if (skipsFrom(episode)) {
            library.previousRegularEpisode(session, seriesId, episode.position(episode.episodeNumber))
        } else {
            library.previousEpisode(session, seriesId, episode.serverId)
        }

    /** 没有季号的不知道排在哪里，照服务器的顺序。 */
    private suspend fun skipsFrom(episode: MediaItem) =
        (episode.seasonNumber ?: 0) != 0 && settings.settings.first().skipSpecials

    private fun MediaItem.position(number: Int?) = EpisodePosition(serverId, seasonNumber, number)

    private val MediaItem.serverId get() = part?.filmId ?: id
}
