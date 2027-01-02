package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.data.TrackOrder
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.ui.OverviewPart

sealed interface DetailUiState {
    data object Loading : DetailUiState

    data class Error(val error: ServerError) : DetailUiState

    /** 电影、单集、视频：可以直接播放，可以选版本、音轨和字幕。 */
    data class Playable(
        val detail: ItemDetail,
        val versionIndex: Int,
        val audioIndex: Int?,
        /** 选中的字幕；null 表示关闭字幕。 */
        val subtitleIndex: Int?,
        /** 音轨和字幕的列表怎么排。 */
        val trackOrder: TrackOrder = TrackOrder.AS_IN_FILE,
    ) : DetailUiState {
        val version: MediaVersion? get() = detail.versions.getOrNull(versionIndex)
    }

    /** 剧集：按季列出单集。从某一季进来的也显示成剧集，选中那一季。 */
    data class Series(
        val detail: ItemDetail,
        /** 有文件的季。 */
        val seasons: List<MediaItem>,
        val selectedSeasonId: String?,
        val episodes: EpisodeList,
        /** 接下来该看的一集，没有时是第一集。 */
        val playTarget: MediaItem?,
        /** 没有文件的单集，设置里没打开时是空的。 */
        val missing: MissingEpisodes = MissingEpisodes(),
        /** 没在重看时为 null。 */
        val rewatch: RewatchState? = null,
    ) : DetailUiState {
        /** 可以选的季：[seasons]，加上只有缺失单集的季。 */
        val shownSeasons: List<MediaItem> = missing.seasonsWith(seasons)

        /** 主按钮播放的那一集：在重看时是重看的下一集。 */
        val mainEpisode: MediaItem? = rewatch?.next ?: playTarget

        /** 没在重看时能不能开始重看。 */
        val canRewatch: Boolean = isWatchedOnce(seasons, episodes)

        /** 还剩多少没看；都看完了、在重看时为 null。 */
        val left: EpisodesLeft? = if (rewatch == null) episodesLeft(seasons, selectedSeasonId, episodes) else null

        /** 按下简介后看到的：整部剧的，加上选中的这一季自己的。 */
        internal fun overviewParts(): List<OverviewPart> {
            val season = shownSeasons.firstOrNull { it.id == selectedSeasonId }
            return listOfNotNull(
                detail.overview?.let { OverviewPart(null, it) },
                season?.overview?.takeIf { it != detail.overview }?.let { OverviewPart(season.name, it) },
            )
        }

        /**
         * 上面显示谁的简介：焦点在某一集 [episode] 上时是这一集的，没写的用它那一季的；在某一季 [season] 上时是这一季的；
         * 都没有时是整部剧的，整部剧没有写的用选中的这一季的。
         */
        fun shownOverview(episode: MediaItem?, season: MediaItem?): String? {
            val shownSeason = season ?: episode?.let {
                shownSeasons.takeIf { all -> all.size > 1 }?.firstOrNull { it.id == selectedSeasonId }
            }
            return episode?.overview ?: shownSeason?.overview ?: detail.overview
                ?: shownSeasons.firstOrNull { it.id == selectedSeasonId }?.overview
        }
    }
}

/** 详情页下面的预告片和花絮、所属合集和更多类似。读不到的部分为空，页面上就不显示。 */
data class RelatedItems(
    val extras: List<MediaItem> = emptyList(),
    val collections: List<CollectionRow> = emptyList(),
    val similar: List<MediaItem> = emptyList(),
)

sealed interface EpisodeList {
    data object Loading : EpisodeList
    data object Failed : EpisodeList

    /** [items] 只有能播放的，缺失的集在 [DetailUiState.Series.missing] 里。 */
    data class Loaded(val items: List<MediaItem>) : EpisodeList
}
