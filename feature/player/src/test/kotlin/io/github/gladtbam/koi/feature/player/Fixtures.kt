package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused

internal fun audioTrack(index: Int, language: String) = AudioTrack(
    index = index, codec = "aac", profile = null, language = language, title = null, channels = 2, isDefault = false,
)

internal fun subtitleTrack(index: Int, language: String, external: Boolean = false) = SubtitleTrack(
    index = index, codec = "ass", language = language, title = null,
    isDefault = false, isForced = false, isExternal = external, isHearingImpaired = false,
)

internal fun mediaVersion(audio: List<AudioTrack> = emptyList(), subtitles: List<SubtitleTrack> = emptyList()) = MediaVersion(
    id = "v", name = "v", container = "mkv", sizeBytes = null, bitrate = null, video = null,
    audioTracks = audio, subtitleTracks = subtitles, defaultAudioIndex = null, defaultSubtitleIndex = null,
)

internal fun episode(id: String) = MediaItem(id = id, type = MediaType.EPISODE, name = id, seriesId = "series")

internal fun movie(id: String) = MediaItem(id = id, type = MediaType.MOVIE, name = id)

internal fun itemDetail(item: MediaItem, version: MediaVersion = mediaVersion()) = ItemDetail(
    item = item, originalTitle = null, overview = null, genres = emptyList(), officialRating = null, communityRating = null,
    endYear = null, continuing = false, backdrop = null, versions = listOf(version),
)

/** [details] 里没有的条目读不到。 */
internal class FakeLibrary : MediaLibraryService by unused() {
    val details = mutableMapOf<String, ServerResult<ItemDetail>>()
    val detailRequests = mutableListOf<String>()
    var nextEpisode: suspend (episodeId: String) -> ServerResult<MediaItem?> = { ServerResult.Success(null) }
    var previousEpisode: suspend (episodeId: String) -> ServerResult<MediaItem?> = { ServerResult.Success(null) }

    override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> {
        detailRequests += itemId
        return details.getValue(itemId)
    }

    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String) = nextEpisode.invoke(episodeId)

    override suspend fun previousEpisode(session: Session, seriesId: String, episodeId: String) = previousEpisode.invoke(episodeId)
}

internal fun playing(item: MediaItem = episode("e1"), version: MediaVersion = mediaVersion()) = PlayingItem(testSession, item, version)

/** 正在播 e1 的播放页。 */
internal fun stage(ready: PlayerUiState.Ready = PlayerUiState.Ready(item = episode("e1"))) = PlayerStage().apply {
    playing = playing()
    show(ready)
}
