package io.github.gladtbam.koi.feature.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MissingEpisode
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.ui.Backdrop
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.FocusRestoringRow
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.seasonName

@Composable
internal fun SeriesContent(
    state: DetailUiState.Series,
    focusMemory: FocusMemory,
    onPlay: () -> Unit,
    /** 返回有没有开始播放第一集。 */
    onStartRewatch: suspend () -> Boolean,
    onStopRewatch: () -> Unit,
    onOpenItem: (String) -> Unit,
    onOpenPerson: (String) -> Unit,
    onOpenFacet: (TitleFacet) -> Unit,
    onSelectSeason: (String) -> Unit,
    onRetryEpisodes: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSetPlayed: (itemId: String, played: Boolean) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    actionFailed: Boolean,
    related: RelatedItems,
    onPlayExtra: (MediaItem) -> Unit,
) {
    val detail = state.detail
    val target = state.mainEpisode
    val listState = rememberLazyListState()
    // 简洁界面只留播放和选集
    val simple = LocalInterfaceEffects.current.simple
    val playFocus = remember { FocusRequester() }
    // 焦点在某一集上时，上面的简介换成这一集的；离开单集那一排时换回剧集的
    var focusedEpisode by remember { mutableStateOf<MediaItem?>(null) }
    // 焦点在某一季上时换成这一季的，不用先选它
    var focusedSeason by remember { mutableStateOf<MediaItem?>(null) }
    val missing = state.missing.inSeason(state.selectedSeasonId)
    val loaded = (state.episodes as? EpisodeList.Loaded)?.items
    val hasEpisodes = loaded != null && (loaded.isNotEmpty() || missing.isNotEmpty())
    Box(modifier = Modifier.fillMaxSize()) {
        Backdrop(detail.backdrop)
        DetailList(listState) {
            item(key = "info") {
                InfoSection(
                    detail = detail,
                    mediaBadges = emptyList(),
                    // 从季或单集那一排按上键回到“播放”，和电影页一样
                    buttonsEntry = if (target != null) playFocus else FocusRequester.Default,
                    actionFailed = actionFailed,
                    progress = joinWithDot(
                        listOfNotNull(
                            state.left?.let { episodesLeftText(it, namesSeason = state.shownSeasons.size > 1) },
                            episodeEndText(target),
                        ),
                    ).ifEmpty { null },
                    overview = state.shownOverview(focusedEpisode, focusedSeason),
                    // 简介在剧集、季和单集之间换来换去，占的行数固定，下面的单集那一排不会上下跳
                    reserveOverviewLines = hasEpisodes || state.shownSeasons.size > 1,
                    overviewParts = state.overviewParts(),
                    overviewModifier = Modifier.restorableFocus(focusMemory, "overview"),
                    modifier = Modifier.scrollToTopOnFocus(listState),
                ) {
                    if (target != null) {
                        val code = episodeCode(target) ?: target.name
                        val label = when {
                            state.rewatch?.next != null -> stringResource(R.string.detail_rewatch_continue, code)
                            target.resumePositionMillis != null -> stringResource(R.string.detail_resume_episode, code)
                            else -> stringResource(R.string.detail_play_episode, code)
                        }
                        DetailButton(
                            onClick = onPlay,
                            modifier = Modifier
                                .focusRequester(playFocus)
                                .restorableFocus(focusMemory, "play", isDefault = true),
                        ) {
                            // 没有集号时用的是片名，可能是一整个文件名
                            Text(
                                label,
                                modifier = Modifier.widthIn(max = 360.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    // 没有播放按钮、没有季可选、读出来也没有单集时，焦点默认放在收藏上
                    val favoriteFirst =
                        target == null && state.shownSeasons.size <= 1 && loaded != null && !hasEpisodes
                    if (!simple) {
                        RewatchButton(
                            rewatching = state.rewatch != null,
                            canRewatch = state.canRewatch,
                            playFocus = playFocus,
                            onStart = onStartRewatch,
                            onStop = onStopRewatch,
                            modifier = Modifier.restorableFocus(focusMemory, "rewatch"),
                        )
                    }
                    if (!simple || favoriteFirst) {
                        FavoriteButton(detail.item.favorite, onToggleFavorite, focusMemory, isDefault = favoriteFirst)
                    }
                    if (!simple) {
                        MarkPlayedButton(
                            series = detail.item,
                            // 只有一季时标记整部剧就够了。只有缺失单集的季没有东西可标
                            season = state.seasons.takeIf { it.size > 1 }
                                ?.firstOrNull { it.id == state.selectedSeasonId },
                            onSetPlayed = onSetPlayed,
                            focusMemory = focusMemory,
                        )
                        RememberedButton(
                            detail.item,
                            playFocus,
                            onForgotten = {},
                            Modifier.restorableFocus(focusMemory, "remembered"),
                        )
                        RefreshMetadataButton(detail.item, Modifier.restorableFocus(focusMemory, "refresh"))
                    }
                }
            }
            // 只有一季时不用选季
            if (state.shownSeasons.size > 1) {
                item(key = "seasons") {
                    FocusRestoringRow(
                        contentPadding = PaddingValues(horizontal = KoiDimens.SafeAreaHorizontal),
                        spacing = 12.dp,
                    ) {
                        items(state.shownSeasons, key = { it.id }) { season ->
                            DetailFilterChip(
                                selected = season.id == state.selectedSeasonId,
                                onClick = { onSelectSeason(season.id) },
                                modifier = Modifier
                                    .restorableFocus(
                                        memory = focusMemory,
                                        key = "season/${season.id}",
                                        // 单集列表还在读时不定：读完可能就有了播放按钮
                                        isDefault = target == null &&
                                            state.episodes !is EpisodeList.Loading &&
                                            season.id == state.selectedSeasonId,
                                    )
                                    .onFocusChanged {
                                        if (it.isFocused) {
                                            focusedSeason = season
                                        } else if (focusedSeason?.id == season.id) {
                                            focusedSeason = null
                                        }
                                    },
                            ) { Text(seasonChipText(season)) }
                        }
                    }
                }
            }
            item(key = "episodes") {
                EpisodesSection(
                    episodes = state.episodes,
                    missing = missing,
                    seasonId = state.selectedSeasonId,
                    targetId = target?.id,
                    focusMemory = focusMemory,
                    // 只有一季、又没有可播放的集时，让第一集获得默认焦点
                    defaultFocusFirst = target == null && state.shownSeasons.size <= 1,
                    onOpenItem = onOpenItem,
                    onItemMenu = onItemMenu,
                    onRetry = onRetryEpisodes,
                    onEpisodeFocused = { focusedEpisode = it },
                )
            }
            if (!simple) {
                relatedSections(detail, related, focusMemory, onOpenItem, onOpenPerson, onOpenFacet, onPlayExtra)
            }
        }
    }
}

/** 季名；只有缺失单集的季，服务器可能连名称也没有，用季号。 */
@Composable
private fun seasonChipText(season: MediaItem): String =
    seasonName(season).ifEmpty { stringResource(R.string.detail_season_number, season.seasonNumber ?: 0) }

@Composable
private fun EpisodesSection(
    episodes: EpisodeList,
    /** 这一季没有文件的单集。 */
    missing: List<MissingEpisode>,
    seasonId: String?,
    /** 要接着看的那一集。 */
    targetId: String?,
    focusMemory: FocusMemory,
    defaultFocusFirst: Boolean,
    onOpenItem: (String) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    onRetry: () -> Unit,
    /** 焦点移到某一集上时是这一集，移出单集那一排时是 null。 */
    onEpisodeFocused: (MediaItem?) -> Unit,
) {
    when (episodes) {
        EpisodeList.Loading -> EpisodesMessage(stringResource(R.string.detail_episodes_loading))
        EpisodeList.Failed -> Row(
            modifier = Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.detail_episodes_failed), style = MaterialTheme.typography.bodyMedium)
            // 没有播放按钮、也没有季可选时，读失败了焦点就放在这里
            DetailButton(
                onClick = onRetry,
                modifier = Modifier.restorableFocus(focusMemory, "episodesRetry", isDefault = defaultFocusFirst),
            ) { Text(stringResource(UiR.string.ui_retry)) }
        }
        is EpisodeList.Loaded -> if (episodes.items.isEmpty() && missing.isEmpty()) {
            EpisodesMessage(stringResource(R.string.detail_no_episodes))
        } else {
            // 换一季时位置和记住的焦点都从头来
            key(seasonId) {
                EpisodeRow(
                    entries = remember(episodes.items, missing) { episodeEntries(episodes.items, missing) },
                    targetId = targetId,
                    focusMemory = focusMemory,
                    defaultFocusFirst = defaultFocusFirst,
                    onOpenItem = onOpenItem,
                    onItemMenu = onItemMenu,
                    onEpisodeFocused = onEpisodeFocused,
                )
            }
        }
    }
}

@Composable
private fun EpisodesMessage(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = 24.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
