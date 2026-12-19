package io.github.gladtbam.koi.feature.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.ui.Backdrop
import io.github.gladtbam.koi.core.ui.EpisodeCard
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.StatusAction
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.TrackListItem
import io.github.gladtbam.koi.core.ui.audioFormatLabel
import io.github.gladtbam.koi.core.ui.audioTrackText
import io.github.gladtbam.koi.core.ui.channelsLabel
import io.github.gladtbam.koi.core.ui.durationText
import io.github.gladtbam.koi.core.ui.dynamicRangeLabel
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.isStyledSubtitle
import io.github.gladtbam.koi.core.ui.loadErrorMessage
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.resolutionLabel
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.subtitleFormatLabel
import io.github.gladtbam.koi.core.ui.subtitleTrackText
import kotlinx.coroutines.launch
import io.github.gladtbam.koi.core.ui.R as UiR

/** 信息区的最大宽度，右边留给背景图。 */
private val InfoMaxWidth = 600.dp

/** 音轨和字幕列表的宽度。 */
private val TrackListWidth = 520.dp

/**
 * 条目详情页。电影、单集和视频显示播放按钮和音轨、字幕选择；剧集按季列出单集。
 *
 * @param onPlay 开始播放。
 * @param onOpenItem 打开另一个条目的详情，比如剧集里的一集、单集所属的剧集。
 */
@Composable
fun DetailScreen(
    itemId: String,
    onPlay: (PlaybackRequest) -> Unit,
    onOpenItem: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DetailViewModel = hiltViewModel<DetailViewModel, DetailViewModel.Factory>(
        creationCallback = { factory -> factory.create(itemId) },
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val focusMemory = rememberFocusMemory()
    Surface(modifier = modifier.fillMaxSize().focusMemoryContainer(focusMemory)) {
        when (val state = uiState) {
            DetailUiState.Loading -> StatusMessage(text = stringResource(R.string.detail_loading))
            is DetailUiState.Error -> StatusMessage(
                text = stringResource(state.error.loadErrorMessage()),
                primaryAction = StatusAction(stringResource(UiR.string.ui_retry), viewModel::retry),
            )
            is DetailUiState.Playable -> {
                // 播放回来后按钮可能变了（比如从头播放后进度被清掉，“从头播放”按钮没了），
                // 焦点所在的按钮消失时重新恢复焦点；焦点还在页面上时 RestoreFocusEffect 不会动它
                RestoreFocusEffect(focusMemory, state.detail.item.id to (state.detail.item.resumePositionMillis != null))
                PlayableContent(
                    state = state,
                    focusMemory = focusMemory,
                    onPlay = { fromStart -> viewModel.playRequest(fromStart)?.let(onPlay) },
                    onOpenItem = onOpenItem,
                    onSelectVersion = viewModel::selectVersion,
                    onSelectAudio = viewModel::selectAudio,
                    onSelectSubtitle = viewModel::selectSubtitle,
                )
            }
            is DetailUiState.Series -> {
                RestoreFocusEffect(focusMemory, state.detail.item.id)
                SeriesContent(
                    state = state,
                    focusMemory = focusMemory,
                    onPlay = { viewModel.seriesPlayRequest()?.let(onPlay) },
                    onOpenItem = onOpenItem,
                    onSelectSeason = viewModel::selectSeason,
                    onRetryEpisodes = viewModel::retryEpisodes,
                )
            }
        }
    }
}

// ---- 电影、单集、视频 ----

// 选版本、选季用的 FilterChip 还是实验性接口；它只影响外观，以后接口变了改起来也简单
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PlayableContent(
    state: DetailUiState.Playable,
    focusMemory: FocusMemory,
    onPlay: (fromStart: Boolean) -> Unit,
    onOpenItem: (String) -> Unit,
    onSelectVersion: (Int) -> Unit,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int?) -> Unit,
) {
    val detail = state.detail
    val item = detail.item
    val version = state.version
    val playFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    Box(modifier = Modifier.fillMaxSize()) {
        Backdrop(detail.backdrop)
        DetailList(listState) {
            item(key = "info") {
                InfoSection(
                    detail = detail,
                    mediaBadges = mediaBadges(state),
                    buttonsEntry = if (version != null) playFocus else FocusRequester.Default,
                    modifier = Modifier.scrollToTopOnFocus(listState),
                ) {
                    if (version != null) {
                        // 播放回来后这里会从“播放”变成“从 X 继续”。用同一个按钮只换文字，焦点才会留在这个按钮上
                        val resume = item.resumePositionMillis
                        Button(
                            onClick = { onPlay(resume == null) },
                            modifier = Modifier
                                .focusRequester(playFocus)
                                .restorableFocus(focusMemory, "play", isDefault = true),
                        ) {
                            Text(
                                if (resume != null) {
                                    stringResource(R.string.detail_resume_from, positionText(resume))
                                } else {
                                    stringResource(R.string.detail_play)
                                },
                            )
                        }
                        if (resume != null) {
                            Button(
                                onClick = { onPlay(true) },
                                modifier = Modifier.restorableFocus(focusMemory, "restart"),
                            ) { Text(stringResource(R.string.detail_restart)) }
                        }
                    }
                    val seriesId = item.seriesId
                    if (item.type == MediaType.EPISODE && seriesId != null) {
                        Button(
                            onClick = { onOpenItem(seriesId) },
                            modifier = Modifier.restorableFocus(focusMemory, "series", isDefault = version == null),
                        ) { Text(stringResource(R.string.detail_go_to_series)) }
                    }
                }
            }
            if (version == null) return@DetailList

            if (detail.versions.size > 1) {
                item(key = "versions") {
                    SectionTitle(stringResource(R.string.detail_versions))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = KoiDimens.SafeAreaHorizontal),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(detail.versions, key = { _, it -> it.id }) { index, it ->
                            FilterChip(
                                selected = index == state.versionIndex,
                                onClick = { onSelectVersion(index) },
                                modifier = Modifier.restorableFocus(focusMemory, "version/${it.id}"),
                            ) { Text(it.name) }
                        }
                    }
                }
            }

            item(key = "audio-title") { SectionTitle(stringResource(R.string.detail_audio)) }
            items(version.audioTracks, key = { "audio/${version.id}/${it.index}" }) { track ->
                val text = audioTrackText(track)
                TrackItem(
                    headline = text.headline,
                    supporting = text.supporting,
                    selected = track.index == state.audioIndex,
                    onClick = { onSelectAudio(track.index) },
                    modifier = Modifier.restorableFocus(focusMemory, "audio/${version.id}/${track.index}"),
                )
            }

            item(key = "subtitle-title") { SectionTitle(stringResource(R.string.detail_subtitles)) }
            item(key = "subtitle-off/${version.id}") {
                TrackItem(
                    headline = stringResource(R.string.detail_subtitles_off),
                    supporting = stringResource(R.string.detail_no_subtitles).takeIf { version.subtitleTracks.isEmpty() },
                    selected = state.subtitleIndex == null,
                    onClick = { onSelectSubtitle(null) },
                    modifier = Modifier.restorableFocus(focusMemory, "subtitle-off/${version.id}"),
                )
            }
            items(version.subtitleTracks, key = { "subtitle/${version.id}/${it.index}" }) { track ->
                val text = subtitleTrackText(track)
                TrackItem(
                    headline = text.headline,
                    supporting = text.supporting,
                    selected = track.index == state.subtitleIndex,
                    onClick = { onSelectSubtitle(track.index) },
                    modifier = Modifier.restorableFocus(focusMemory, "subtitle/${version.id}/${track.index}"),
                )
            }
        }
    }
}

/** 标题下面一排技术标签：分辨率、动态范围、选中的音轨，有特效字幕时标出来。 */
@Composable
private fun mediaBadges(state: DetailUiState.Playable): List<String> {
    val version = state.version ?: return emptyList()
    val audio = version.audioTracks.firstOrNull { it.index == state.audioIndex }
    val styled = version.subtitleTracks.firstOrNull { isStyledSubtitle(it.codec) }
    return listOfNotNull(
        version.video?.let { resolutionLabel(it) },
        version.video?.let { dynamicRangeLabel(it.dynamicRange) },
        audio?.let { listOfNotNull(audioFormatLabel(it.codec, it.profile), channelsLabel(it.channels)).joinToString(" ") }
            ?.ifEmpty { null },
        styled?.let { stringResource(R.string.detail_styled_subtitles, subtitleFormatLabel(it.codec).orEmpty()) },
    )
}

@Composable
private fun TrackItem(
    headline: String,
    supporting: String?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TrackListItem(
        headline = headline,
        supporting = supporting,
        selected = selected,
        onClick = onClick,
        modifier = modifier
            .padding(horizontal = KoiDimens.SafeAreaHorizontal)
            .widthIn(max = TrackListWidth),
    )
}

// ---- 剧集 ----

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SeriesContent(
    state: DetailUiState.Series,
    focusMemory: FocusMemory,
    onPlay: () -> Unit,
    onOpenItem: (String) -> Unit,
    onSelectSeason: (String) -> Unit,
    onRetryEpisodes: () -> Unit,
) {
    val detail = state.detail
    val target = state.playTarget
    val listState = rememberLazyListState()
    // 焦点在某一集上时，上面的简介换成这一集的；离开单集那一排时换回剧集的
    var focusedEpisode by remember { mutableStateOf<MediaItem?>(null) }
    val hasEpisodes = (state.episodes as? EpisodeList.Loaded)?.items?.isNotEmpty() == true
    Box(modifier = Modifier.fillMaxSize()) {
        Backdrop(detail.backdrop)
        DetailList(listState) {
            item(key = "info") {
                InfoSection(
                    detail = detail,
                    mediaBadges = emptyList(),
                    buttonsEntry = FocusRequester.Default,
                    overview = focusedEpisode?.overview ?: detail.overview,
                    // 简介在剧集和单集之间换来换去，占的行数固定，下面的单集那一排不会上下跳
                    reserveOverviewLines = hasEpisodes,
                    modifier = Modifier.scrollToTopOnFocus(listState),
                ) {
                    if (target != null) {
                        val code = episodeCode(target) ?: target.name
                        val label = if (target.resumePositionMillis != null) {
                            stringResource(R.string.detail_resume_episode, code)
                        } else {
                            stringResource(R.string.detail_play_episode, code)
                        }
                        Button(
                            onClick = onPlay,
                            modifier = Modifier.restorableFocus(focusMemory, "play", isDefault = true),
                        ) { Text(label) }
                    }
                }
            }
            // 只有一季时不用选季
            if (state.seasons.size > 1) {
                item(key = "seasons") {
                    LazyRow(
                        modifier = Modifier.focusRestorer(),
                        contentPadding = PaddingValues(horizontal = KoiDimens.SafeAreaHorizontal),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(state.seasons, key = { it.id }) { season ->
                            FilterChip(
                                selected = season.id == state.selectedSeasonId,
                                onClick = { onSelectSeason(season.id) },
                                modifier = Modifier.restorableFocus(
                                    memory = focusMemory,
                                    key = "season/${season.id}",
                                    isDefault = target == null && season.id == state.selectedSeasonId,
                                ),
                            ) { Text(season.name) }
                        }
                    }
                }
            }
            item(key = "episodes") {
                EpisodesSection(
                    episodes = state.episodes,
                    focusMemory = focusMemory,
                    // 只有一季、又没有可播放的集时，让第一集获得默认焦点
                    defaultFocusFirst = target == null && state.seasons.size <= 1,
                    onOpenItem = onOpenItem,
                    onRetry = onRetryEpisodes,
                    onEpisodeFocused = { focusedEpisode = it },
                )
            }
        }
    }
}

@Composable
private fun EpisodesSection(
    episodes: EpisodeList,
    focusMemory: FocusMemory,
    defaultFocusFirst: Boolean,
    onOpenItem: (String) -> Unit,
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
            Button(onClick = onRetry) { Text(stringResource(UiR.string.ui_retry)) }
        }
        is EpisodeList.Loaded -> if (episodes.items.isEmpty()) {
            EpisodesMessage(stringResource(R.string.detail_no_episodes))
        } else {
            LazyRow(
                modifier = Modifier
                    .focusRestorer()
                    .onFocusChanged { if (!it.hasFocus) onEpisodeFocused(null) },
                // 上下留出空间，卡片获得焦点放大时不会被裁掉
                contentPadding = PaddingValues(horizontal = KoiDimens.SafeAreaHorizontal, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                itemsIndexed(episodes.items, key = { _, it -> it.id }) { index, episode ->
                    EpisodeCard(
                        item = episode,
                        onClick = { onOpenItem(episode.id) },
                        modifier = Modifier
                            .restorableFocus(
                                memory = focusMemory,
                                key = "episode/${episode.id}",
                                isDefault = defaultFocusFirst && index == 0,
                            )
                            .onFocusChanged { if (it.isFocused) onEpisodeFocused(episode) },
                    )
                }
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

// ---- 共用 ----

/**
 * 详情页的纵向列表：上下留出安全区，各部分自己处理左右边距，横向列表才能贴到屏幕边缘。
 *
 * 电视上列表默认把获得焦点的那一项滚到离顶部约三成的地方，详情页一打开焦点在“播放”上，
 * 整页就往上滚，标题被切掉一半。这里改成只在焦点项看不全时才滚，滚到刚好看全为止。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailList(state: LazyListState, content: LazyListScope.() -> Unit) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides MinimalBringIntoView) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(vertical = KoiDimens.SafeAreaVertical),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** 焦点项已经看得全就不滚；看不全时滚到刚好看全，比屏幕还高时对齐上沿。 */
@OptIn(ExperimentalFoundationApi::class)
private val MinimalBringIntoView = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val trailing = offset + size
        return when {
            offset >= 0f && trailing <= containerSize -> 0f
            offset < 0f || size > containerSize -> offset
            else -> trailing - containerSize
        }
    }
}

/**
 * 焦点回到最上面的标题和按钮时，整页滚回顶部：只把按钮滚进屏幕的话，上面的标题还是被切掉的。
 */
@Composable
private fun Modifier.scrollToTopOnFocus(state: LazyListState): Modifier {
    val scope = rememberCoroutineScope()
    return onFocusChanged { if (it.hasFocus) scope.launch { state.animateScrollToItem(0) } }
}

/** 标题、基本信息、技术标签、简介和按钮。 */
@Composable
private fun InfoSection(
    detail: ItemDetail,
    mediaBadges: List<String>,
    /** 从下面移上来时焦点先到这个按钮，之后回到上次停留的按钮。 */
    buttonsEntry: FocusRequester,
    modifier: Modifier = Modifier,
    overview: String? = detail.overview,
    /** 为 true 时简介固定占 [OVERVIEW_LINES] 行，换成别的简介时下面的内容不会跳动。 */
    reserveOverviewLines: Boolean = false,
    buttons: @Composable () -> Unit,
) {
    val item = detail.item
    Column(
        modifier = modifier
            .padding(horizontal = KoiDimens.SafeAreaHorizontal)
            .widthIn(max = InfoMaxWidth),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 单集上面一行是剧名和集号
        if (item.type == MediaType.EPISODE) {
            val eyebrow = listOfNotNull(item.seriesName, episodeCode(item)).joinToString("·")
            if (eyebrow.isNotEmpty()) {
                Text(eyebrow, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            text = item.name,
            style = MaterialTheme.typography.headlineLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        detail.originalTitle?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        metaLine(detail)?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (mediaBadges.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                mediaBadges.forEach { MediaBadge(it) }
            }
        }
        if (overview != null || reserveOverviewLines) {
            Text(
                text = overview.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                minLines = if (reserveOverviewLines) OVERVIEW_LINES else 1,
                maxLines = OVERVIEW_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 不加的话，从下面的列表按上键会落到离得最近的按钮（常常是“前往剧集”），而不是“播放”。
        // focusRestorer 只设置焦点属性，要配一个 focusGroup 才生效（LazyRow 自带，Row 没有）
        Row(
            modifier = Modifier
                .padding(top = 8.dp)
                .focusRestorer(buttonsEntry)
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) { buttons() }
    }
}

private const val OVERVIEW_LINES = 4

/** 年份、片长、分级、评分、类型，用间隔号连起来。 */
@Composable
private fun metaLine(detail: ItemDetail): String? {
    val item = detail.item
    val year = item.productionYear
    val endYear = detail.endYear
    val years = when {
        year == null -> null
        item.type != MediaType.SERIES -> year.toString()
        detail.continuing -> "$year·${stringResource(R.string.detail_continuing)}"
        endYear != null && endYear != year -> stringResource(R.string.detail_years_range, year, endYear)
        else -> year.toString()
    }
    return listOfNotNull(
        years,
        item.runTimeMillis?.takeIf { item.type != MediaType.SERIES }?.let { durationText(it) },
        detail.officialRating,
        detail.communityRating?.let { stringResource(R.string.detail_rating, it) },
        detail.genres.take(3).joinToString(" / ").ifEmpty { null },
    ).joinToString("·").ifEmpty { null }
}

@Composable
private fun MediaBadge(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.border), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = KoiDimens.SafeAreaHorizontal)
            .padding(top = 12.dp),
        style = MaterialTheme.typography.titleMedium,
    )
}
