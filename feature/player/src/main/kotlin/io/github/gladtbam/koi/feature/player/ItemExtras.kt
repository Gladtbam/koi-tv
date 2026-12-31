package io.github.gladtbam.koi.feature.player

import androidx.compose.ui.graphics.ImageBitmap
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TrickplayInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 不耽误开始播放、另外读的：服务器标的片段、拖动预览的缩略图、控制栏下方的“本季剧集”。
 * 读不到（出错、令牌失效）时界面上没有，不提示。
 */
internal class ItemExtras(
    private val stage: PlayerStage,
    private val scope: CoroutineScope,
    private val playbackService: PlaybackService,
    private val library: MediaLibraryService,
) {
    /** 这一集的拖动预览缩略图；服务器没生成时为 null。 */
    private var thumbnails: TrickplayThumbnails? = null
    private var thumbnailsJob: Job? = null
    private var segmentsJob: Job? = null
    private var seasonJob: Job? = null

    /** 这一集现在有的缩略图。开始播放前要等别的，其间可能就问到了，所以显示界面时才取。 */
    val trickplay: TrickplayInfo? get() = thumbnails?.info

    /** 开始播放前调用：详情里带着时马上就有 [trickplay]；没带时另外问服务器，问到了再显示。 */
    fun loadThumbnails(session: Session, itemId: String, version: MediaVersion) {
        fun use(options: List<TrickplayInfo>) {
            thumbnails = TrickplayGrid.choose(options)?.let { info ->
                TrickplayThumbnails(info, scope) { index ->
                    (
                        playbackService.trickplayTile(session, itemId, version.id, info.width, index)
                            as? ServerResult.Success
                        )?.value
                }
            }
        }
        thumbnailsJob?.cancel()
        use(version.trickplay.orEmpty())
        if (version.trickplay == null) {
            thumbnailsJob = scope.launch {
                use((playbackService.trickplay(session, itemId) as? ServerResult.Success)?.value.orEmpty())
                stage.update { if (it.item.id == itemId) it.copy(trickplay = trickplay) else it }
            }
        }
    }

    suspend fun thumbnail(index: Int): ImageBitmap? = thumbnails?.thumbnail(index)

    /** 开始播放后调用。 */
    fun load(session: Session, detail: ItemDetail) {
        loadSegments(session, detail)
        loadSeasonEpisodes(session, detail.item)
    }

    /** 服务器标了片段就换成服务器的；取不到时继续用章节名推断的。详情里已经带着时不再问服务器。 */
    private fun loadSegments(session: Session, detail: ItemDetail) {
        segmentsJob?.cancel()
        segmentsJob = scope.launch {
            val server = detail.segments
                ?: (playbackService.mediaSegments(session, detail.item.id) as? ServerResult.Success)?.value.orEmpty()
            if (server.isEmpty()) return@launch
            val marked = SkipSegments.resolve(server, detail.chapters, detail.item.runTimeMillis)
            // 服务器只标了片头时，听出来的片尾留着
            val segments = stage.playing?.heard?.addTo(marked) ?: marked
            stage.update { it.copy(skipSegments = segments) }
        }
    }

    private fun loadSeasonEpisodes(session: Session, item: MediaItem) {
        seasonJob?.cancel()
        val seriesId = item.seriesId
        val seasonId = item.seasonId
        if (item.type != MediaType.EPISODE || seriesId == null || seasonId == null) return
        seasonJob = scope.launch {
            val episodes = (library.episodes(session, seriesId, seasonId) as? ServerResult.Success)?.value
            stage.update {
                if (it.item.id != item.id) return@update it
                it.copy(seasonEpisodes = episodes ?: it.seasonEpisodes, seasonKnown = true)
            }
        }
    }
}
