package io.github.gladtbam.koi.feature.detail

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Surface
import io.github.gladtbam.koi.core.designsystem.theme.TintedTheme
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.ui.LoadErrorMessage
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.onPlayKey
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.rememberImageTint
import io.github.gladtbam.koi.core.ui.seriesTitle
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.workTitle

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
    TintedTheme(rememberImageTint(uiState.poster)) {
        Surface(
            modifier = modifier
                .fillMaxSize()
                .announced(uiState.spokenTitle())
                .focusMemoryContainer(focusMemory)
                // 焦点不在别的作品上时，和按“播放”一样
                .onPlayKey {
                    when (uiState) {
                        is DetailUiState.Playable -> viewModel.playRequest(fromStart = false)
                        is DetailUiState.Series -> viewModel.seriesPlayRequest()
                        else -> null
                    }?.let(onPlay)
                },
        ) {
            when (val state = uiState) {
                DetailUiState.Loading -> StatusMessage(text = stringResource(R.string.detail_loading), loading = true)
                is DetailUiState.Error -> LoadErrorMessage(state.error, viewModel::retry)
                is DetailUiState.Playable -> {
                    // 播放回来后按钮可能变了（比如从头播放后进度被清掉，“从头播放”按钮没了），
                    // 焦点所在的按钮消失时重新恢复焦点；焦点还在页面上时 RestoreFocusEffect 不会动它
                    RestoreFocusEffect(
                        focusMemory,
                        state.detail.item.id to (state.detail.item.resumePositionMillis != null),
                    )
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
                        onForgotten = viewModel::chooseTracksAgain,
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
}

/** 页面的强调色从它里面取。没有海报的用横版图片。 */
private val DetailUiState.poster: ItemImage?
    get() = when (this) {
        is DetailUiState.Playable -> detail.item
        is DetailUiState.Series -> detail.item
        else -> null
    }?.let { it.poster ?: it.thumb }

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
