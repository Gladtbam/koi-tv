package io.github.gladtbam.koi.feature.player

import androidx.annotation.OptIn
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.ControlButton
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.TitleLogo
import io.github.gladtbam.koi.core.ui.isScreenReaderOn
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.core.ui.unlessDisabled
import kotlinx.coroutines.flow.first

/**
 * 控制栏：顶部是标题和时钟，底部是进度条、时间和按钮；上下两块从屏幕边缘向里渐隐，不再是两条整块的色带。
 * 打开时焦点在进度条上，左右键快进快退，下键到按钮（从进度条往下先到播放暂停）。
 * 播放控制按钮在左边，字幕、音轨等面板按钮在右边。
 * 按钮只有图标，焦点停在哪个按钮上就在它下面显示名字。
 */
@OptIn(UnstableApi::class)
@Composable
internal fun PlayerControls(
    state: PlayerUiState.Ready,
    logo: TitleLogo?,
    player: Player,
    scrubber: Scrubber,
    seekBarFocus: FocusRequester,
    onScrub: (forward: Boolean, repeatCount: Int) -> Unit,
    onSeekBarCenter: () -> Unit,
    onTogglePlay: () -> Unit,
    onStop: () -> Unit,
    settings: PlaybackSettings,
    onSeekBy: (forward: Boolean, stepMillis: Long) -> Unit,
    onPreviousEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onOpen: (ControlButton) -> Unit,
    onOpenMore: () -> Unit,
    row: OsdRow?,
    onRowChange: (OsdRow?) -> Unit,
    onSelectChapter: (Chapter) -> Unit,
    onSelectEpisode: (MediaItem) -> Unit,
    loadThumbnail: suspend (Int) -> ImageBitmap?,
    onBottomBarTop: (Float) -> Unit,
    storedMillis: () -> Long,
    /** 右上角时间下面的一行，网速和缓冲。 */
    belowClock: @Composable () -> Unit = {},
) {
    val progress = rememberOsdProgress(player, scrubber.target, storedMillis)
    val item = state.item
    val simple = LocalInterfaceEffects.current.simple
    // 从进度条按下键先到播放暂停
    val playFocus = remember { FocusRequester() }
    val buttonsFocus = remember { FocusRequester() }

    // 下方的章节、本季剧集。“当前那一项”按打开控制栏时的位置算，控制栏开着时不跟着变
    val openPosition = remember { player.currentPosition }
    val episodes = state.seasonEpisodes
    val currentChapter = remember(state.chapters) {
        state.chapters.indexOfLast { it.startMillis <= openPosition }.coerceAtLeast(0)
    }
    val currentEpisode = remember(episodes, item.id) { episodes.indexOfFirst { it.id == item.id }.coerceAtLeast(0) }
    val rows = buildList {
        if (state.chapters.isNotEmpty() && !simple) add(OsdRow.CHAPTERS)
        if (episodes.size > 1 && !simple) add(OsdRow.EPISODES)
    }
    val chapterFocus = remember(currentChapter) { OsdRowFocus(currentChapter) }
    val episodeFocus = remember(currentEpisode) { OsdRowFocus(currentEpisode) }
    val rowFocus = mapOf(OsdRow.CHAPTERS to chapterFocus, OsdRow.EPISODES to episodeFocus)
    var rowsFocused by remember { mutableStateOf(false) }
    // 焦点在哪一排，整个控制栏就往上移到露出那一排
    val rowBottoms = remember { mutableStateMapOf<OsdRow, Int>() }
    val scroll by animateIntAsState(row?.let { rowBottoms[it] } ?: 0, spring<Int>().unlessDisabled(), label = "osdRows")
    val currentScroll by rememberUpdatedState(scroll)
    val screenReaderOn = isScreenReaderOn()
    LaunchedEffect(row) {
        withFrameNanos { }
        // 读屏不理会还在屏幕外的控件，等移上来再给焦点
        if (screenReaderOn && row in rows) snapshotFlow { currentScroll == rowBottoms[row] }.first { it }
        when {
            // 从下面回到按钮时，回到原来那个按钮
            row == null -> if (rowsFocused) buttonsFocus.tryRequestFocus()
            row in rows -> rowFocus.getValue(row).enter()
        }
    }

    // 下方的几排挂在屏幕下边外面，往上移时露出来
    Layout(
        modifier = Modifier.fillMaxSize().clipToBounds().osdRowsPointer(rows, row, onRowChange),
        content = {
            OsdFrame(
                clock = { Clock(progress.remainingMillis, state.playbackSpeed, state.sleepTimer, belowClock) },
                title = { PlayerTitles(state, logo) },
                bottom = {
                    OsdSeekBar(
                        player = player,
                        isPlaying = state.isPlaying,
                        progress = progress,
                        scrubber = scrubber,
                        focusRequester = seekBarFocus,
                        downTarget = playFocus,
                        onScrub = onScrub,
                        onCenter = onSeekBarCenter,
                        // 往上移时不报告：字幕留在原来的位置，下方的几排盖着它
                        onTop = { if (currentScroll == 0) onBottomBarTop(it) },
                        chapters = state.chapters,
                        segments = state.skipSegments,
                        trickplay = state.trickplay,
                        loadThumbnail = loadThumbnail,
                    )
                    OsdButtonRow(
                        state = state,
                        seekSeconds = settings.seekSeconds,
                        panelButtons = settings.controlBar.available(state, onBar = true),
                        playFocus = playFocus,
                        rowFocus = buttonsFocus,
                        below = rows.firstOrNull(),
                        onRowChange = onRowChange,
                        onTogglePlay = onTogglePlay,
                        onStop = onStop,
                        onSeekBy = onSeekBy,
                        onPreviousEpisode = onPreviousEpisode,
                        onNextEpisode = onNextEpisode,
                        onOpen = onOpen,
                        onOpenMore = onOpenMore,
                    )
                },
            )
            OsdRows(
                rows = rows,
                focus = rowFocus,
                chapters = state.chapters,
                currentChapter = currentChapter,
                positionMillis = openPosition,
                durationMillis = progress.durationMillis,
                trickplay = state.trickplay,
                loadThumbnail = loadThumbnail,
                episodes = episodes,
                currentEpisodeId = item.id,
                onMove = onRowChange,
                onRowBottom = { which, bottom -> rowBottoms[which] = bottom },
                onSelectChapter = onSelectChapter,
                onSelectEpisode = onSelectEpisode,
                modifier = Modifier.onFocusChanged { rowsFocused = it.hasFocus },
            )
        },
    ) { measurables, constraints ->
        val main = measurables[0].measure(constraints)
        val below = measurables[1].measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        layout(constraints.maxWidth, constraints.maxHeight) {
            main.place(0, -scroll)
            below.place(0, constraints.maxHeight - scroll)
        }
    }
}
