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
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.SuggestionChip
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.canMarkPlayedUpTo
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.CastMember
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.MissingEpisode
import io.github.gladtbam.koi.core.model.PersonKind
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.ui.Backdrop
import io.github.gladtbam.koi.core.ui.CardRow
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.EpisodeCard
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.FocusRestoringRow
import io.github.gladtbam.koi.core.ui.PersonCard
import io.github.gladtbam.koi.core.ui.PosterCard
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.StatusAction
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.TitleLogoImage
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.audioFormatLabel
import io.github.gladtbam.koi.core.ui.audioTrackText
import io.github.gladtbam.koi.core.ui.channelsLabel
import io.github.gladtbam.koi.core.ui.durationText
import io.github.gladtbam.koi.core.ui.dynamicRangeLabel
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.isStyledSubtitle
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.loadErrorMessage
import io.github.gladtbam.koi.core.ui.otherTitle
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.rememberTitleLogo
import io.github.gladtbam.koi.core.ui.resolutionLabel
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.screenWidth
import io.github.gladtbam.koi.core.ui.seasonName
import io.github.gladtbam.koi.core.ui.seriesTitle
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.spokenToggle
import io.github.gladtbam.koi.core.ui.subtitleFormatLabel
import io.github.gladtbam.koi.core.ui.subtitleTrackText
import io.github.gladtbam.koi.core.ui.workTitle
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** 文字占去掉边距后的七成宽，右边留给背景图。按比例算，界面调大时也不会压到背景图亮的那一侧。 */
internal const val INFO_WIDTH_FRACTION = 0.7f

/** 音轨和字幕列表的宽度。 */
private val TrackListWidth = 520.dp

/**
 * 条目详情页。电影、单集和视频显示播放按钮和音轨、字幕选择；剧集按季列出单集。
 *
 * @param onPlay 开始播放。
 * @param onOpenItem 打开另一个条目的详情，比如剧集里的一集、单集所属的剧集。
 * @param onItemMenu 在单集卡片上按住确认键，打开卡片菜单。
 * @param onDeleted 从服务器删掉了这一项，关上这一页。
 */
@Composable
fun DetailScreen(
    itemId: String,
    onPlay: (PlaybackRequest) -> Unit,
    onOpenItem: (String) -> Unit,
    onOpenPerson: (String) -> Unit,
    onOpenFacet: (TitleFacet) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    onDeleted: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DetailViewModel = hiltViewModel<DetailViewModel, DetailViewModel.Factory>(
        creationCallback = { factory -> factory.create(itemId) },
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val actionFailed by viewModel.actionFailed.collectAsStateWithLifecycle()
    val related by viewModel.related.collectAsStateWithLifecycle()
    val focusMemory = rememberFocusMemory()
    Surface(modifier = modifier.fillMaxSize().announced(uiState.spokenTitle()).focusMemoryContainer(focusMemory)) {
        when (val state = uiState) {
            DetailUiState.Loading -> StatusMessage(text = stringResource(R.string.detail_loading), loading = true)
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
                    onPlayUnrecorded = { viewModel.playRequest(fromStart = true, recorded = false)?.let(onPlay) },
                    onOpenItem = onOpenItem,
                    onOpenPerson = onOpenPerson,
                    onOpenFacet = onOpenFacet,
                    onSelectVersion = viewModel::selectVersion,
                    onSelectAudio = viewModel::selectAudio,
                    onSelectSubtitle = viewModel::selectSubtitle,
                    onToggleFavorite = viewModel::toggleFavorite,
                    onTogglePlayed = viewModel::togglePlayed,
                    onMarkPlayedUpTo = viewModel::markPlayedUpTo,
                    onDeleted = onDeleted,
                    actionFailed = actionFailed,
                    related = related,
                    onPlayExtra = { onPlay(viewModel.extraPlayRequest(it)) },
                )
            }
            is DetailUiState.Series -> {
                // 没看过的剧服务器给不出接下来该看的一集，播放按钮要等单集列表读出来才有（播第一集），
                // 所以单集列表读完后才定默认焦点给谁（见 SeriesContent），那时再恢复一次。焦点已经在页面上时不动
                RestoreFocusEffect(
                    memory = focusMemory,
                    key = listOf(
                        state.detail.item.id,
                        state.mainEpisode != null,
                        state.episodes is EpisodeList.Loading,
                        // “重看”“停止重看”可能在播放回来后没了
                        state.rewatch != null || state.canRewatch,
                    ),
                )
                SeriesContent(
                    state = state,
                    focusMemory = focusMemory,
                    onPlay = { viewModel.seriesPlayRequest()?.let(onPlay) },
                    onStartRewatch = { viewModel.startRewatch()?.also(onPlay) != null },
                    onStopRewatch = viewModel::stopRewatch,
                    onOpenItem = onOpenItem,
                    onOpenPerson = onOpenPerson,
                    onOpenFacet = onOpenFacet,
                    onSelectSeason = viewModel::selectSeason,
                    onRetryEpisodes = viewModel::retryEpisodes,
                    onToggleFavorite = viewModel::toggleFavorite,
                    onSetPlayed = viewModel::setPlayed,
                    onItemMenu = onItemMenu,
                    actionFailed = actionFailed,
                    related = related,
                    onPlayExtra = { onPlay(viewModel.extraPlayRequest(it)) },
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
    onPlayUnrecorded: () -> Unit,
    onOpenItem: (String) -> Unit,
    onOpenPerson: (String) -> Unit,
    onOpenFacet: (TitleFacet) -> Unit,
    onSelectVersion: (Int) -> Unit,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int?) -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePlayed: () -> Unit,
    onMarkPlayedUpTo: () -> Unit,
    onDeleted: () -> Unit,
    actionFailed: Boolean,
    related: RelatedItems,
    onPlayExtra: (MediaItem) -> Unit,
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
                    actionFailed = actionFailed,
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
                                when {
                                    resume == null -> stringResource(R.string.detail_play)
                                    // 位置是第一段的，上次可能看到了后面的某一段，开始播放时才去找
                                    detail.partCount > 1 -> stringResource(R.string.detail_resume)
                                    else -> stringResource(R.string.detail_resume_from, positionText(resume))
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
                    // 没有能播放的版本、也不是单集时，焦点默认放在收藏上，不然整页没有焦点
                    FavoriteButton(
                        favorite = item.favorite,
                        onToggle = onToggleFavorite,
                        focusMemory = focusMemory,
                        isDefault = version == null && !(item.type == MediaType.EPISODE && seriesId != null),
                    )
                    PlayedButton(item, onTogglePlayed, onMarkPlayedUpTo, focusMemory)
                    if (version != null) {
                        Button(
                            onClick = onPlayUnrecorded,
                            modifier = Modifier.restorableFocus(focusMemory, "unrecorded"),
                        ) { Text(stringResource(R.string.detail_play_unrecorded)) }
                    }
                    RefreshMetadataButton(item, Modifier.restorableFocus(focusMemory, "refresh"))
                    DeleteButton(detail, onDeleted, Modifier.restorableFocus(focusMemory, "delete"))
                }
            }
            if (version != null) {
                trackRows(state, version, focusMemory, onSelectVersion, onSelectAudio, onSelectSubtitle)
            }
            relatedSections(detail, related, focusMemory, onOpenItem, onOpenPerson, onOpenFacet, onPlayExtra)
        }
    }
}

/** 版本、音轨、字幕各一行，写着当前选的，按下从右侧弹出面板；最后一行是选中的版本的文件信息。 */
private fun LazyListScope.trackRows(
    state: DetailUiState.Playable,
    version: MediaVersion,
    focusMemory: FocusMemory,
    onSelectVersion: (Int) -> Unit,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int?) -> Unit,
) {
    val detail = state.detail
    val rowModifier = Modifier
        .padding(horizontal = KoiDimens.SafeAreaHorizontal)
        .widthIn(max = TrackListWidth)
    if (detail.versions.size > 1) {
        item(key = "versions") {
            ChoiceSettingRow(
                title = stringResource(R.string.detail_versions),
                value = version.name,
                options = detail.versions,
                isSelected = { it.id == version.id },
                label = { it.name },
                onSelect = { chosen -> onSelectVersion(detail.versions.indexOf(chosen)) },
                modifier = rowModifier.restorableFocus(focusMemory, "versions"),
            )
        }
    }
    if (version.audioTracks.isNotEmpty()) {
        item(key = "audio") {
            val selected = version.audioTracks.firstOrNull { it.index == state.audioIndex }
            ChoiceSettingRow(
                title = stringResource(R.string.detail_audio),
                value = selected?.let { audioTrackText(it).headline }.orEmpty(),
                options = version.audioTracks,
                isSelected = { it.index == state.audioIndex },
                label = { audioTrackText(it).headline },
                optionDetail = { audioTrackText(it).supporting },
                onSelect = { onSelectAudio(it.index) },
                modifier = rowModifier.restorableFocus(focusMemory, "audio"),
            )
        }
    }
    item(key = "subtitles") {
        val off = stringResource(R.string.detail_subtitles_off)
        val noSubtitles = stringResource(R.string.detail_no_subtitles).takeIf { version.subtitleTracks.isEmpty() }
        val selected = version.subtitleTracks.firstOrNull { it.index == state.subtitleIndex }
        ChoiceSettingRow(
            title = stringResource(R.string.detail_subtitles),
            value = selected?.let { subtitleTrackText(it).headline } ?: off,
            // 第一项是关闭字幕
            options = listOf<SubtitleTrack?>(null) + version.subtitleTracks,
            isSelected = { it?.index == state.subtitleIndex },
            label = { track -> track?.let { subtitleTrackText(it).headline } ?: off },
            optionDetail = { track -> if (track == null) noSubtitles else subtitleTrackText(track).supporting },
            onSelect = { onSelectSubtitle(it?.index) },
            modifier = rowModifier.restorableFocus(focusMemory, "subtitles"),
        )
    }
    item(key = "file") {
        FileInfoRow(version, modifier = rowModifier.restorableFocus(focusMemory, "file"))
    }
}

/** 页面最下面依次是预告片和花絮、所属合集（每个合集一行）、演职人员、类型和标签、更多类似；没有的不显示。 */
private fun LazyListScope.relatedSections(
    detail: ItemDetail,
    related: RelatedItems,
    focusMemory: FocusMemory,
    onOpenItem: (String) -> Unit,
    onOpenPerson: (String) -> Unit,
    onOpenFacet: (TitleFacet) -> Unit,
    onPlayExtra: (MediaItem) -> Unit,
) {
    if (related.extras.isNotEmpty()) {
        item(key = "extras") {
            CardRow(title = stringResource(R.string.detail_extras), modifier = Modifier.showWholeOnFocus()) {
                items(related.extras, key = { it.id }) { extra ->
                    EpisodeCard(
                        item = extra,
                        onClick = { onPlayExtra(extra) },
                        modifier = Modifier.restorableFocus(focusMemory, "extra/${extra.id}"),
                    )
                }
            }
        }
    }
    related.collections.forEach { row ->
        item(key = "collection/${row.collection.id}") {
            ItemsRow(
                title = stringResource(R.string.detail_collection_row, row.collection.name),
                items = row.items,
                focusKeyPrefix = "collection/${row.collection.id}",
                focusMemory = focusMemory,
                onOpenItem = onOpenItem,
            )
        }
    }
    castSection(detail.people, focusMemory, onOpenPerson)
    // 单集的类型和标签一般是照抄剧集的，在剧集页上点
    if (detail.item.type != MediaType.EPISODE) facetSection(detail.facets, focusMemory, onOpenFacet)
    if (related.similar.isNotEmpty()) {
        item(key = "similar") {
            ItemsRow(
                title = stringResource(R.string.detail_similar),
                items = related.similar,
                focusKeyPrefix = "similar",
                focusMemory = focusMemory,
                onOpenItem = onOpenItem,
            )
        }
    }
}

/** 类型、制作公司和标签一行，点了列出服务器上的同类；没有时不显示。 */
@OptIn(ExperimentalTvMaterial3Api::class)
private fun LazyListScope.facetSection(facets: List<TitleFacet>, focusMemory: FocusMemory, onOpenFacet: (TitleFacet) -> Unit) {
    if (facets.isEmpty()) return
    item(key = "facets") {
        CardRow(title = stringResource(R.string.detail_facets), modifier = Modifier.showWholeOnFocus()) {
            items(facets, key = { "${it.kind}/${it.id}" }) { facet ->
                SuggestionChip(
                    onClick = { onOpenFacet(facet) },
                    modifier = Modifier.restorableFocus(focusMemory, "facet/${facet.kind}/${facet.id}"),
                ) { Text(facet.name) }
            }
        }
    }
}

@Composable
private fun ItemsRow(
    title: String,
    items: List<MediaItem>,
    focusKeyPrefix: String,
    focusMemory: FocusMemory,
    onOpenItem: (String) -> Unit,
) {
    CardRow(title = title, modifier = Modifier.showWholeOnFocus()) {
        items(items, key = { it.id }) { item ->
            PosterCard(
                item = item,
                onClick = { onOpenItem(item.id) },
                modifier = Modifier.restorableFocus(focusMemory, "$focusKeyPrefix/${item.id}"),
            )
        }
    }
}

/** 演职人员一行；没有时不显示。 */
private fun LazyListScope.castSection(people: List<CastMember>, focusMemory: FocusMemory, onOpenPerson: (String) -> Unit) {
    if (people.isEmpty()) return
    item(key = "cast") {
        CardRow(title = stringResource(R.string.detail_cast), modifier = Modifier.showWholeOnFocus()) {
            items(people, key = { it.personId }) { member ->
                PersonCard(
                    name = member.name,
                    subtitle = castSubtitle(member),
                    image = member.image,
                    onClick = { onOpenPerson(member.personId) },
                    modifier = Modifier.restorableFocus(focusMemory, "person/${member.personId}"),
                )
            }
        }
    }
}

/** 演员写演的角色；没写角色的和幕后人员写分工，兼任几种时都写上。 */
@Composable
private fun castSubtitle(member: CastMember): String? {
    member.character?.let { return it }
    return member.kinds.mapNotNull { kind ->
        when (kind) {
            PersonKind.ACTOR -> R.string.detail_person_actor
            PersonKind.GUEST_STAR -> R.string.detail_person_guest_star
            PersonKind.DIRECTOR -> R.string.detail_person_director
            PersonKind.WRITER -> R.string.detail_person_writer
            PersonKind.PRODUCER -> R.string.detail_person_producer
            PersonKind.COMPOSER -> R.string.detail_person_composer
            PersonKind.CREATOR -> R.string.detail_person_creator
            PersonKind.OTHER -> null
        }
    }.map { stringResource(it) }.joinToString(" / ").ifEmpty { null }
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

// ---- 剧集 ----

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SeriesContent(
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
                    overview = state.shownOverview(focusedEpisode, focusedSeason),
                    // 简介在剧集、季和单集之间换来换去，占的行数固定，下面的单集那一排不会上下跳
                    reserveOverviewLines = hasEpisodes || state.shownSeasons.size > 1,
                    modifier = Modifier.scrollToTopOnFocus(listState),
                ) {
                    if (target != null) {
                        val code = episodeCode(target) ?: target.name
                        val label = when {
                            state.rewatch?.next != null -> stringResource(R.string.detail_rewatch_continue, code)
                            target.resumePositionMillis != null -> stringResource(R.string.detail_resume_episode, code)
                            else -> stringResource(R.string.detail_play_episode, code)
                        }
                        Button(
                            onClick = onPlay,
                            modifier = Modifier
                                .focusRequester(playFocus)
                                .restorableFocus(focusMemory, "play", isDefault = true),
                        ) { Text(label) }
                    }
                    RewatchButton(
                        rewatching = state.rewatch != null,
                        canRewatch = state.canRewatch,
                        playFocus = playFocus,
                        onStart = onStartRewatch,
                        onStop = onStopRewatch,
                        modifier = Modifier.restorableFocus(focusMemory, "rewatch"),
                    )
                    // 没有播放按钮、没有季可选、读出来也没有单集时，焦点默认放在收藏上
                    FavoriteButton(
                        favorite = detail.item.favorite,
                        onToggle = onToggleFavorite,
                        focusMemory = focusMemory,
                        isDefault = target == null && state.shownSeasons.size <= 1 && loaded != null && !hasEpisodes,
                    )
                    MarkPlayedButton(
                        series = detail.item,
                        // 只有一季时标记整部剧就够了。只有缺失单集的季没有东西可标
                        season = state.seasons.takeIf { it.size > 1 }?.firstOrNull { it.id == state.selectedSeasonId },
                        onSetPlayed = onSetPlayed,
                        focusMemory = focusMemory,
                    )
                    RefreshMetadataButton(detail.item, Modifier.restorableFocus(focusMemory, "refresh"))
                }
            }
            // 只有一季时不用选季
            if (state.shownSeasons.size > 1) {
                item(key = "seasons") {
                    FocusRestoringRow(contentPadding = PaddingValues(horizontal = KoiDimens.SafeAreaHorizontal), spacing = 12.dp) {
                        items(state.shownSeasons, key = { it.id }) { season ->
                            FilterChip(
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
                                        if (it.isFocused) focusedSeason = season else if (focusedSeason?.id == season.id) focusedSeason = null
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
            relatedSections(detail, related, focusMemory, onOpenItem, onOpenPerson, onOpenFacet, onPlayExtra)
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
            Button(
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

// ---- 共用 ----

/**
 * 详情页的纵向列表：上下留出安全区，各部分自己处理左右边距，横向列表才能贴到屏幕边缘。
 *
 * 电视上列表默认把获得焦点的那一项滚到离顶部约三成的地方，详情页一打开焦点在“播放”上，
 * 整页就往上滚，标题被切掉一半。这里改成只在焦点项看不全时才滚，滚到刚好看全为止，
 * 上下留出安全边距，免得贴着屏幕边缘的那一行被电视的过扫描切掉。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DetailList(state: LazyListState, content: LazyListScope.() -> Unit) {
    val marginPx = with(LocalDensity.current) { KoiDimens.SafeAreaVertical.toPx() }
    val bringIntoView = remember(marginPx) { minimalBringIntoView(marginPx) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(vertical = KoiDimens.SafeAreaVertical),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** 焦点项在上下边距以内就不滚；超出时滚到刚好进到边距以内，比这段空间还高时对齐上边距。 */
@OptIn(ExperimentalFoundationApi::class)
private fun minimalBringIntoView(marginPx: Float) = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val top = marginPx
        val bottom = containerSize - marginPx
        val trailing = offset + size
        return when {
            offset >= top && trailing <= bottom -> 0f
            offset < top || size > bottom - top -> offset - top
            else -> trailing - bottom
        }
    }
}

/**
 * 焦点移进这一块时把整块滚进屏幕。焦点所在的卡片只要求把卡片本身滚进来，
 * 往下移时卡片下面的名字和标题会被切在屏幕外面。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.showWholeOnFocus(): Modifier {
    val requester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    return bringIntoViewRequester(requester)
        .onFocusChanged { if (it.hasFocus) scope.launch { requester.bringIntoView() } }
}

/**
 * 焦点回到最上面的标题和按钮时，整页滚回顶部：只把按钮滚进屏幕的话，上面的标题还是被切掉的。
 */
@Composable
internal fun Modifier.scrollToTopOnFocus(state: LazyListState): Modifier {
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
    /** 收藏或标记看过没存上，在按钮下面短暂提示。 */
    actionFailed: Boolean = false,
    buttons: @Composable () -> Unit,
) {
    val item = detail.item
    Column(
        modifier = modifier
            .padding(horizontal = KoiDimens.SafeAreaHorizontal)
            .fillMaxWidth(INFO_WIDTH_FRACTION),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 单集上面一行是剧名和集号
        if (item.type == MediaType.EPISODE) {
            val eyebrow = listOfNotNull(seriesTitle(item), episodeCode(item)).joinToString("·")
            if (eyebrow.isNotEmpty()) {
                Text(eyebrow, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val title = if (item.type == MediaType.EPISODE) item.name else workTitle(item)
        val logo = rememberTitleLogo(item.logo)
        if (logo != null) {
            TitleLogoImage(logo, Alignment.BottomStart)
        } else {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val names = listOfNotNull(title.takeIf { logo != null }, otherTitle(item, detail.originalTitle))
        if (names.isNotEmpty()) {
            Text(
                text = joinWithDot(names),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
        // focusRestorer 只设置焦点属性，要配一个 focusGroup 才生效（LazyRow 自带，FlowRow 没有）
        // 按钮多时可以超出上面文字的宽度；一行放不下时（英文界面、界面调大）换行
        FlowRow(
            modifier = Modifier
                .padding(top = 8.dp)
                .wrapContentWidth(align = Alignment.Start, unbounded = true)
                .widthIn(max = screenWidth() - KoiDimens.SafeAreaHorizontal * 2)
                .focusRestorer(buttonsEntry)
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { buttons() }
        if (actionFailed) {
            val failed = stringResource(R.string.detail_action_failed)
            Text(
                text = failed,
                modifier = Modifier.spokenNow(failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun FavoriteButton(favorite: Boolean, onToggle: () -> Unit, focusMemory: FocusMemory, isDefault: Boolean = false) {
    val state = stringResource(if (favorite) R.string.detail_favorited else R.string.detail_unfavorited)
    Button(
        onClick = onToggle,
        modifier = Modifier.restorableFocus(focusMemory, "favorite", isDefault = isDefault).spokenToggle(state),
    ) {
        Text(stringResource(if (favorite) R.string.detail_unfavorite else R.string.detail_favorite))
    }
}

/**
 * 标记看过或没看过。单集还可以连之前的一起标记，按下从右侧弹出面板；电影和视频按一下就改。
 */
@Composable
private fun PlayedButton(item: MediaItem, onTogglePlayed: () -> Unit, onMarkPlayedUpTo: () -> Unit, focusMemory: FocusMemory) {
    val markText = stringResource(if (item.played) R.string.detail_mark_unplayed else R.string.detail_mark_played)
    val upToText = stringResource(R.string.detail_mark_played_up_to)
    var open by remember { mutableStateOf(false) }
    Button(
        onClick = { if (item.canMarkPlayedUpTo) open = true else onTogglePlayed() },
        modifier = Modifier.restorableFocus(focusMemory, "played")
            .spokenToggle(stringResource(if (item.played) UiR.string.ui_played else UiR.string.ui_not_played)),
    ) {
        Text(if (item.canMarkPlayedUpTo) stringResource(R.string.detail_watched_status) else markText)
    }
    if (!open) return
    ChoicePanel(
        title = stringResource(R.string.detail_watched_status),
        options = listOf(false, true),
        isSelected = { false },
        label = { upTo -> if (upTo) upToText else markText },
        onSelect = { upTo -> if (upTo) onMarkPlayedUpTo() else onTogglePlayed() },
        onDismiss = { open = false },
        showSelection = false,
    )
}

/** 剧集页标记看过：按下从右侧弹出面板，整部剧或选中的那一季标记为看过或没看过。 */
@Composable
private fun MarkPlayedButton(
    series: MediaItem,
    season: MediaItem?,
    onSetPlayed: (itemId: String, played: Boolean) -> Unit,
    focusMemory: FocusMemory,
) {
    var open by remember { mutableStateOf(false) }
    Button(onClick = { open = true }, modifier = Modifier.restorableFocus(focusMemory, "played")) {
        Text(stringResource(R.string.detail_watched_status))
    }
    if (!open) return
    val options = buildList {
        add(MarkPlayed(series.id, played = true, seasonName = null))
        add(MarkPlayed(series.id, played = false, seasonName = null))
        if (season != null) {
            add(MarkPlayed(season.id, played = true, seasonName = seasonName(season)))
            add(MarkPlayed(season.id, played = false, seasonName = seasonName(season)))
        }
    }
    ChoicePanel(
        title = stringResource(R.string.detail_watched_status),
        options = options,
        isSelected = { false },
        label = { option ->
            when {
                option.seasonName == null && option.played -> stringResource(R.string.detail_mark_series_played)
                option.seasonName == null -> stringResource(R.string.detail_mark_series_unplayed)
                option.played -> stringResource(R.string.detail_mark_season_played, option.seasonName)
                else -> stringResource(R.string.detail_mark_season_unplayed, option.seasonName)
            }
        },
        onSelect = { onSetPlayed(it.itemId, it.played) },
        onDismiss = { open = false },
        showSelection = false,
    )
}

/** 面板里的一项：把整部剧（[seasonName] 为 null）或一季标记为看过或没看过。 */
private data class MarkPlayed(val itemId: String, val played: Boolean, val seasonName: String?)

private const val OVERVIEW_LINES = 4

/** 年份、片长、分级、评分、类型，用间隔号连起来。 */
@Composable
private fun metaLine(detail: ItemDetail): String? {
    val item = detail.item
    val year = item.productionYear
    val endYear = detail.endYear
    val premiere = detail.premiereDate?.takeIf { item.type != MediaType.SERIES }?.let { dateText(it) }
    val years = when {
        // 电影和单集写完整的日期，剧集写起止年份
        premiere != null -> premiere
        year == null -> null
        item.type != MediaType.SERIES -> year.toString()
        detail.continuing -> "$year·${stringResource(R.string.detail_continuing)}"
        endYear != null && endYear != year -> stringResource(R.string.detail_years_range, year, endYear)
        else -> year.toString()
    }
    return listOfNotNull(
        years,
        // 分段影片这里的时长只是第一段的，写段数
        if (detail.partCount > 1) {
            pluralStringResource(R.plurals.detail_parts, detail.partCount, detail.partCount)
        } else {
            item.runTimeMillis?.takeIf { item.type != MediaType.SERIES }?.let { durationText(it) }
        },
        detail.officialRating,
        detail.communityRating?.let { stringResource(R.string.detail_rating, it) },
        detail.criticRating?.let { stringResource(R.string.detail_critic_rating, it.roundToInt()) },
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

/** 打开详情页时读屏念的：片名，单集前面加上剧名和集号。 */
@Composable
private fun DetailUiState.spokenTitle(): String? {
    val item = when (this) {
        is DetailUiState.Playable -> detail.item
        is DetailUiState.Series -> detail.item
        else -> return null
    }
    if (item.type != MediaType.EPISODE) return workTitle(item)
    return spokenList(seriesTitle(item), episodeCode(item), item.name)
}
