package io.github.gladtbam.koi.feature.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.ui.Backdrop
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.audioFormatLabel
import io.github.gladtbam.koi.core.ui.audioTrackText
import io.github.gladtbam.koi.core.ui.channelsLabel
import io.github.gladtbam.koi.core.ui.dynamicRangeLabel
import io.github.gladtbam.koi.core.ui.isStyledSubtitle
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.core.ui.resolutionLabel
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.subtitleFormatLabel
import io.github.gladtbam.koi.core.ui.subtitleTrackText

/** 音轨和字幕列表的宽度。 */
private val TrackListWidth = 520.dp

// 选版本、选季用的 FilterChip 还是实验性接口；它只影响外观，以后接口变了改起来也简单
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PlayableContent(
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
    /** “记住的选择”里清除了几样。 */
    onForgotten: () -> Unit,
    actionFailed: Boolean,
    related: RelatedItems,
    onPlayExtra: (MediaItem) -> Unit,
) {
    val detail = state.detail
    val item = detail.item
    val version = state.version
    val playFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    // 简洁界面只留播放和去整部剧选集
    val simple = LocalInterfaceEffects.current.simple
    Box(modifier = Modifier.fillMaxSize()) {
        Backdrop(detail.backdrop)
        val trackRow = Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal).widthIn(max = TrackListWidth)
        DetailList(listState) {
            item(key = "info") {
                InfoSection(
                    detail = detail,
                    mediaBadges = mediaBadges(state),
                    buttonsEntry = if (version != null) playFocus else FocusRequester.Default,
                    actionFailed = actionFailed,
                    progress = watchTimesText(detail),
                    overviewModifier = Modifier.restorableFocus(focusMemory, "overview"),
                    modifier = Modifier.scrollToTopOnFocus(listState),
                ) {
                    if (version != null) {
                        // 播放回来后这里会从“播放”变成“从 X 继续”。用同一个按钮只换文字，焦点才会留在这个按钮上
                        val resume = item.resumePositionMillis
                        DetailButton(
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
                            DetailButton(
                                onClick = { onPlay(true) },
                                modifier = Modifier.restorableFocus(focusMemory, "restart"),
                            ) { Text(stringResource(R.string.detail_restart)) }
                        }
                    }
                    val seriesId = item.seriesId
                    if (item.type == MediaType.EPISODE && seriesId != null) {
                        DetailButton(
                            onClick = { onOpenItem(seriesId) },
                            modifier = Modifier.restorableFocus(focusMemory, "series", isDefault = version == null),
                        ) { Text(stringResource(R.string.detail_go_to_series)) }
                    }
                    // 没有能播放的版本、也不是单集时，焦点默认放在收藏上，不然整页没有焦点
                    val favoriteFirst = version == null && !(item.type == MediaType.EPISODE && seriesId != null)
                    if (!simple || favoriteFirst) {
                        FavoriteButton(item.favorite, onToggleFavorite, focusMemory, isDefault = favoriteFirst)
                    }
                    if (!simple) {
                        PlayedButton(item, onTogglePlayed, onMarkPlayedUpTo, focusMemory)
                        if (version != null) {
                            DetailButton(
                                onClick = onPlayUnrecorded,
                                modifier = Modifier.restorableFocus(focusMemory, "unrecorded"),
                            ) { Text(stringResource(R.string.detail_play_unrecorded)) }
                        }
                        RememberedButton(
                            item,
                            playFocus,
                            onForgotten,
                            Modifier.restorableFocus(focusMemory, "remembered"),
                        )
                        RefreshMetadataButton(item, Modifier.restorableFocus(focusMemory, "refresh"))
                        DeleteButton(detail, onDeleted, Modifier.restorableFocus(focusMemory, "delete"))
                    }
                }
            }
            if (simple) return@DetailList
            if (version != null) {
                trackRows(state, version, trackRow, focusMemory, onSelectVersion, onSelectAudio, onSelectSubtitle)
            }
            relatedSections(detail, related, focusMemory, onOpenItem, onOpenPerson, onOpenFacet, onPlayExtra)
        }
    }
}

/** 版本、音轨、字幕各一行，写着当前选的，按下从右侧弹出面板；最后一行是选中的版本的文件信息。 */
private fun LazyListScope.trackRows(
    state: DetailUiState.Playable,
    version: MediaVersion,
    rowModifier: Modifier,
    focusMemory: FocusMemory,
    onSelectVersion: (Int) -> Unit,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int?) -> Unit,
) {
    val detail = state.detail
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
                value = selected?.let { audioTrackText(it).oneLine }.orEmpty(),
                options = state.trackOrder.audio(version.audioTracks),
                isSelected = { it.index == state.audioIndex },
                label = { audioTrackText(it).headline },
                optionDetail = { audioTrackText(it).supporting },
                onSelect = { onSelectAudio(it.index) },
                modifier = rowModifier.restorableFocus(focusMemory, "audio"),
            )
        }
    }
    item(key = "subtitles") {
        // 一条字幕都没有时没有什么可关的，写“无”
        val none = version.subtitleTracks.isEmpty()
        val off = stringResource(if (none) UiR.string.ui_no_subtitles else R.string.detail_subtitles_off)
        val noSubtitles = stringResource(R.string.detail_no_subtitles).takeIf { none }
        val selected = version.subtitleTracks.firstOrNull { it.index == state.subtitleIndex }
        ChoiceSettingRow(
            title = stringResource(R.string.detail_subtitles),
            value = selected?.let { subtitleTrackText(it).oneLine } ?: off,
            // 第一项是关闭字幕
            options = listOf<SubtitleTrack?>(null) + state.trackOrder.subtitles(version.subtitleTracks),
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

/** 标题下面一排技术标签：分辨率、动态范围、选中的音轨，有特效字幕时标出来。 */
@Composable
private fun mediaBadges(state: DetailUiState.Playable): List<String> {
    val version = state.version ?: return emptyList()
    val audio = version.audioTracks.firstOrNull { it.index == state.audioIndex }
    val styled = version.subtitleTracks.firstOrNull { isStyledSubtitle(it.codec) }
    return listOfNotNull(
        version.video?.let { resolutionLabel(it) },
        version.video?.let { dynamicRangeLabel(it.dynamicRange) },
        audio?.let {
            listOfNotNull(audioFormatLabel(it.codec, it.profile), channelsLabel(it.channels)).joinToString(" ")
        }
            ?.ifEmpty { null },
        styled?.let { stringResource(R.string.detail_styled_subtitles, subtitleFormatLabel(it.codec).orEmpty()) },
    )
}
