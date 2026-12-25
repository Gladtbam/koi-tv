package io.github.gladtbam.koi.feature.player

import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.OnVideoTextShadow
import io.github.gladtbam.koi.core.icons.KoiIcon
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.SegmentType
import io.github.gladtbam.koi.core.model.TrickplayInfo
import io.github.gladtbam.koi.core.ui.NetworkImage
import io.github.gladtbam.koi.core.ui.clockFormat
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.isScreenReaderOn
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.notSpoken
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.core.ui.screenWidth
import io.github.gladtbam.koi.core.ui.spokenAs
import io.github.gladtbam.koi.core.ui.spokenTime
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.player.engine.TranscodeReason
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** 控制栏显示时每隔多久刷新一次进度；收起后不刷新。 */
internal const val PROGRESS_TICK_MS = 500L

private val PREVIEW_WIDTH = 240.dp
private val PREVIEW_GAP = 12.dp

/**
 * 上下渐隐在屏幕边缘的不透明度，和往里多延伸的距离。
 * 遮罩只压暗一点，不挡画面；亮画面上的字靠 [osdStyle] 的阴影看清。
 */
internal const val EDGE_ALPHA = 0.55f
internal val FADE_EXTRA = 40.dp

private val BUTTON_SIZE = 48.dp
internal val PLAY_BUTTON_SIZE = 56.dp
internal val BUTTON_GAP = 12.dp
private const val ICON_SCALE = 0.55f

/** 箭头中间的数字和图标大小的比例，以及往下挪多少。 */
private const val NUMBER_SCALE = 0.36f
private const val NUMBER_OFFSET = 0.04f

/** 按钮排成一行放不下时（界面调大了）一起缩小的比例，见 [osdButtonScale]。 */
private val LocalOsdButtonScale = compositionLocalOf { 1f }

private const val CLOCK_TICK_MS = 1_000L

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
    player: Player,
    scrubTarget: Long?,
    seekBarFocus: FocusRequester,
    onScrub: (forward: Boolean, repeatCount: Int) -> Unit,
    onSeekBarCenter: () -> Unit,
    onTogglePlay: () -> Unit,
    onStop: () -> Unit,
    seekSeconds: SeekSeconds,
    onSeekBy: (forward: Boolean, stepMillis: Long) -> Unit,
    onPreviousEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onOpenPanel: (SidePanel) -> Unit,
    onOpenInfo: () -> Unit,
    row: OsdRow?,
    onRowChange: (OsdRow?) -> Unit,
    onSelectChapter: (Chapter) -> Unit,
    onSelectEpisode: (MediaItem) -> Unit,
    loadThumbnail: suspend (Int) -> ImageBitmap?,
    onBottomBarTop: (Float) -> Unit,
) {
    val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = PROGRESS_TICK_MS)
    val duration = progress.durationMs.takeIf { it > 0 }
    val shownPosition = scrubTarget ?: progress.currentPositionMs
    val item = state.item
    val isEpisode = item.type == MediaType.EPISODE && item.seriesName != null
    val scrim = KoiTheme.colors.playerScrim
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
        if (state.chapters.isNotEmpty()) add(OsdRow.CHAPTERS)
        if (episodes.size > 1) add(OsdRow.EPISODES)
    }
    val chapterFocus = remember(currentChapter) { OsdRowFocus(currentChapter) }
    val episodeFocus = remember(currentEpisode) { OsdRowFocus(currentEpisode) }
    val rowFocus = mapOf(OsdRow.CHAPTERS to chapterFocus, OsdRow.EPISODES to episodeFocus)
    var rowsFocused by remember { mutableStateOf(false) }
    // 焦点在哪一排，整个控制栏就往上移到露出那一排
    val rowBottoms = remember { mutableStateMapOf<OsdRow, Int>() }
    val scroll by animateIntAsState(targetValue = row?.let { rowBottoms[it] } ?: 0, label = "osdRows")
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
        modifier = Modifier.fillMaxSize().clipToBounds(),
        content = {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(*edgeFade(scrim, edgeAtTop = true)))
                        .padding(
                            start = KoiDimens.SafeAreaHorizontal,
                            end = KoiDimens.SafeAreaHorizontal,
                            top = KoiDimens.SafeAreaVertical,
                            bottom = FADE_EXTRA,
                        ),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isEpisode) item.seriesName.orEmpty() else item.name,
                            style = osdStyle(MaterialTheme.typography.headlineMedium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val episodeText = if (isEpisode) listOfNotNull(episodeCode(item), item.name).joinToString("·") else null
                        val subtitle = listOfNotNull(episodeText, filmPartText(item)).joinToString("·")
                        if (subtitle.isNotEmpty()) {
                            Text(
                                text = subtitle,
                                style = osdStyle(MaterialTheme.typography.titleMedium),
                                color = osdSecondaryColor(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        state.serverStream?.let {
                            Text(
                                text = serverStreamText(it),
                                style = osdStyle(MaterialTheme.typography.labelLarge),
                                color = osdSecondaryColor(),
                                maxLines = 1,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(24.dp))
                    Clock(
                        remainingMillis = duration?.let { OsdTime.remainingMillis(shownPosition, it) },
                        speed = state.playbackSpeed,
                        sleepTimer = state.sleepTimer,
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(*edgeFade(scrim, edgeAtTop = false)))
                        .padding(
                            start = KoiDimens.SafeAreaHorizontal,
                            end = KoiDimens.SafeAreaHorizontal,
                            top = FADE_EXTRA,
                            bottom = KoiDimens.SafeAreaVertical,
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // 字幕移到进度条上方，不和下面的进度条、时间、按钮重叠
                    // 往上移时不报告：字幕留在原来的位置，下方的几排盖着它
                    Box(modifier = Modifier.onGloballyPositioned { if (currentScroll == 0) onBottomBarTop(it.positionInRoot().y) }) {
                        // 拖动时在进度条上方、对着目标位置显示预览
                        if (scrubTarget != null && duration != null) {
                            AboveAnchor(fraction = (scrubTarget.toFloat() / duration).coerceIn(0f, 1f)) {
                                ScrubPreview(
                                    positionMillis = scrubTarget,
                                    chapters = state.chapters,
                                    trickplay = state.trickplay,
                                    loadThumbnail = loadThumbnail,
                                )
                            }
                        }
                        SeekBar(
                            player = player,
                            scrubTarget = scrubTarget,
                            isPlaying = state.isPlaying,
                            positionMillis = shownPosition,
                            bufferedMillis = progress.bufferedPositionMs,
                            durationMillis = duration,
                            chapters = state.chapters,
                            segments = state.skipSegments,
                            focusRequester = seekBarFocus,
                            downTarget = playFocus,
                            onScrub = onScrub,
                            onCenter = onSeekBarCenter,
                        )
                    }
                    Row {
                        Text(text = positionText(shownPosition), style = osdStyle(MaterialTheme.typography.bodyLarge))
                        Spacer(modifier = Modifier.weight(1f))
                        if (duration != null) {
                            Text(
                                text = stringResource(R.string.player_remaining, positionText(OsdTime.remainingMillis(shownPosition, duration))),
                                style = osdStyle(MaterialTheme.typography.bodyLarge),
                                color = osdSecondaryColor(),
                            )
                        }
                    }
                    val canGoPrevious = item.canGoPrevious || state.queuedPrevious
                    val canGoNext = item.canGoNext || state.queuedNext
                    val buttonCount = OSD_FIXED_BUTTONS + (if (canGoPrevious) 1 else 0) + (if (canGoNext) 1 else 0) +
                        (if (state.qualityOptions.size > 1) 1 else 0) + (if (state.chapters.isNotEmpty()) 1 else 0)
                    val buttonScale = osdButtonScale(screenWidth() - KoiDimens.SafeAreaHorizontal * 2, buttonCount)
                    // 按钮名字不占高度，按钮按中线对齐，大小不同也在一条线上
                    CompositionLocalProvider(LocalOsdButtonScale provides buttonScale) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                // 从下面回来时回到原来那个按钮；focusRestorer 要配 focusGroup 才生效
                                .focusRequester(buttonsFocus)
                                .focusRestorer(playFocus)
                                .focusGroup()
                                .onPreviewKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown && rows.isNotEmpty()) {
                                        onRowChange(rows.first())
                                        true
                                    } else {
                                        false
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(BUTTON_GAP * buttonScale),
                        ) {
                            if (canGoPrevious) {
                                val label = when {
                                    (item.part?.number ?: 1) > 1 -> R.string.player_previous_part
                                    state.queuedPrevious -> R.string.player_previous_item
                                    else -> R.string.player_previous_episode
                                }
                                OsdButton(KoiIcons.SkipPrevious, stringResource(label), onPreviousEpisode)
                            }
                            OsdButton(
                                icon = KoiIcons.SeekBack,
                                label = stringResource(R.string.player_seek_back, seekSeconds.back.toString()),
                                onClick = { onSeekBy(false, seekSeconds.backMillis) },
                                number = seekSeconds.back,
                            )
                            OsdButton(
                                icon = if (state.wantsToPlay) KoiIcons.Pause else KoiIcons.PlayArrow,
                                label = stringResource(if (state.wantsToPlay) R.string.player_pause else R.string.player_play),
                                onClick = onTogglePlay,
                                size = PLAY_BUTTON_SIZE,
                                modifier = Modifier.focusRequester(playFocus),
                            )
                            OsdButton(KoiIcons.Stop, stringResource(R.string.player_stop), onStop)
                            OsdButton(
                                icon = KoiIcons.SeekForward,
                                label = stringResource(R.string.player_seek_forward, seekSeconds.forward.toString()),
                                onClick = { onSeekBy(true, seekSeconds.forwardMillis) },
                                number = seekSeconds.forward,
                            )
                            if (canGoNext) {
                                val label = when {
                                    item.part?.let { it.number < it.count } == true -> R.string.player_next_part
                                    state.queuedNext -> R.string.player_next_item
                                    else -> R.string.player_next_episode
                                }
                                OsdButton(KoiIcons.SkipNext, stringResource(label), onNextEpisode)
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            OsdButton(KoiIcons.Subtitles, stringResource(R.string.player_subtitles), { onOpenPanel(SidePanel.Subtitles) })
                            OsdButton(KoiIcons.VolumeUp, stringResource(R.string.player_audio), { onOpenPanel(SidePanel.Audio) })
                            if (state.qualityOptions.size > 1) {
                                OsdButton(KoiIcons.HighQuality, stringResource(R.string.player_quality), { onOpenPanel(SidePanel.Quality) })
                            }
                            OsdButton(KoiIcons.AspectRatio, stringResource(R.string.player_picture), { onOpenPanel(SidePanel.Picture) })
                            OsdButton(KoiIcons.Speed, stringResource(R.string.player_speed), { onOpenPanel(SidePanel.Speed) })
                            OsdButton(KoiIcons.Bedtime, stringResource(R.string.player_sleep_timer), { onOpenPanel(SidePanel.SleepTimer) })
                            OsdButton(
                                label = stringResource(R.string.player_jump_to_time),
                                onClick = { onOpenPanel(SidePanel.JumpToTime) },
                                // 数字比图标更看得出是输入时间
                                content = { iconSize, _ -> IconNumber(JUMP_ICON_TEXT, fontSize = iconSize * JUMP_TEXT_SCALE) },
                            )
                            if (state.chapters.isNotEmpty()) {
                                OsdButton(KoiIcons.Toc, stringResource(R.string.player_chapters), { onRowChange(OsdRow.CHAPTERS) })
                            }
                            OsdButton(KoiIcons.Info, stringResource(R.string.player_info), onOpenInfo)
                            OsdButton(KoiIcons.MoreHoriz, stringResource(R.string.player_more), { onOpenPanel(SidePanel.More) })
                        }
                    }
                }
            }
            OsdRows(
                rows = rows,
                focus = rowFocus,
                chapters = state.chapters,
                currentChapter = currentChapter,
                positionMillis = openPosition,
                durationMillis = duration,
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

/**
 * 从里向屏幕边缘的渐隐：靠里的一小段很快变暗，靠近边缘的大半段都够暗，亮画面上字和进度条也看得清。
 * [edgeAtTop] 为 true 时最暗的一边在上面。
 */
internal fun edgeFade(scrim: Color, edgeAtTop: Boolean): Array<Pair<Float, Color>> {
    val stops = listOf(0f to 0f, 0.5f to EDGE_ALPHA * 0.6f, 1f to EDGE_ALPHA)
    val ordered = if (edgeAtTop) stops.map { (at, alpha) -> 1f - at to alpha }.reversed() else stops
    return ordered.map { (at, alpha) -> at to scrim.copy(alpha = alpha) }.toTypedArray()
}

/** 控制栏上叠在画面上的次要文字。普通的灰字在亮画面上看不清，用浅一些的灰加阴影。 */
@Composable
internal fun osdSecondaryColor(): Color = KoiTheme.colors.playerTextSecondary

/** 控制栏上的文字加一层阴影，遮罩很淡时在亮画面上也看得清。 */
internal fun osdStyle(style: TextStyle): TextStyle = style.copy(shadow = OnVideoTextShadow)

/** 右上角的时钟和“结束于”。时间格式跟随系统的 12/24 小时设置。 */
@Composable
internal fun Clock(remainingMillis: Long?, speed: Float, sleepTimer: SleepTimer?) {
    val context = LocalContext.current
    val format = remember(context) { clockFormat(context) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(CLOCK_TICK_MS - now % CLOCK_TICK_MS)
            now = System.currentTimeMillis()
        }
    }
    Column(horizontalAlignment = Alignment.End) {
        Text(text = format.format(Date(now)), style = osdStyle(MaterialTheme.typography.headlineMedium))
        // 变速播放时在“结束于”前面写上速度，结束时间已经按速度算过；定了睡眠定时也写上
        val speedLabel = if (speed != 1f) speedText(speed) else null
        val sleepLabel = sleepTimer?.let { sleepTimerText(it, now) }
        val endsAtLabel = remainingMillis?.let {
            stringResource(R.string.player_ends_at, format.format(Date(OsdTime.endsAtMillis(now, it, speed))))
        }
        val labels = listOfNotNull(speedLabel, sleepLabel, endsAtLabel)
        if (labels.isNotEmpty()) {
            Text(
                text = joinWithDot(labels),
                style = osdStyle(MaterialTheme.typography.titleMedium),
                color = osdSecondaryColor(),
            )
        }
    }
}

/** 一直都有的按钮：后退、播放暂停、停止、前进，字幕、音轨、画面比例、速度、睡眠定时、跳到指定时间、播放信息、更多。 */
private const val OSD_FIXED_BUTTONS = 12

/** “跳到指定时间”按钮上的字。 */
private const val JUMP_ICON_TEXT = "0:00"
private const val JUMP_TEXT_SCALE = 0.58f

/** [count] 个按钮和它们之间的间隔排进 [available] 要缩小到几成，放得下时不变。左右两组中间也算一个间隔。 */
internal fun osdButtonScale(available: Dp, count: Int): Float {
    val needed = BUTTON_SIZE * count + (PLAY_BUTTON_SIZE - BUTTON_SIZE) + BUTTON_GAP * count
    return (available / needed).coerceAtMost(1f)
}

/** 只有图标的按钮，获得焦点时换成填充图标。 */
@Composable
internal fun OsdButton(
    icon: KoiIcons,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = BUTTON_SIZE,
    /** 写在图标中间的数，后退和前进的箭头用。 */
    number: Int? = null,
) = OsdButton(label, onClick, modifier, size) { iconSize, focused ->
    KoiIcon(icon = icon, contentDescription = null, filled = focused, modifier = Modifier.size(iconSize))
    if (number != null) {
        // 箭头那个圆的圆心比图标的中心低一点
        IconNumber(number.toString(), fontSize = iconSize * NUMBER_SCALE, modifier = Modifier.offset(y = iconSize * NUMBER_OFFSET))
    }
}

/**
 * 控制栏上的按钮，获得焦点时在下面显示 [label]。名字不占宽度也不占高度，按钮之间的距离和对齐都不受影响。
 * [content] 的参数是图标的大小和有没有焦点。
 */
@Composable
private fun OsdButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = BUTTON_SIZE,
    content: @Composable (iconSize: Dp, focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaledSize = size * LocalOsdButtonScale.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        IconButton(
            onClick = onClick,
            colors = IconButtonDefaults.colors(
                containerColor = KoiTheme.colors.osdButton,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            modifier = Modifier
                .size(scaledSize)
                .spokenAs(label)
                .onFocusChanged { focused = it.isFocused },
        ) {
            content(scaledSize * ICON_SCALE, focused)
        }
        Text(
            text = label,
            style = osdStyle(MaterialTheme.typography.labelMedium),
            maxLines = 1,
            modifier = Modifier
                .notSpoken()
                .zeroSizeBelow()
                .padding(top = 6.dp)
                .alpha(if (focused) 1f else 0f),
        )
    }
}

/** 按钮上当图标用的数字，大小跟着图标走，不受系统字号影响。 */
@Composable
private fun IconNumber(text: String, fontSize: Dp, modifier: Modifier = Modifier) {
    val scaled = with(LocalDensity.current) { fontSize.toSp() }
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = scaled,
            lineHeight = scaled,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
        ),
        maxLines = 1,
        softWrap = false,
        modifier = modifier.notSpoken(),
    )
}

/** 按内容的实际大小画在自己位置的下方、水平居中，但对外报告大小为 0，不占布局。 */
private fun Modifier.zeroSizeBelow(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(
        constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity, minHeight = 0, maxHeight = Constraints.Infinity),
    )
    layout(0, 0) { placeable.place(-placeable.width / 2, 0) }
}

/**
 * 进度条。获得焦点时变粗并显示圆点，左右键拖动，确认键立即跳转。
 * 章节的分界画成进度条上的缺口，可以跳过的片段画在进度条下面。
 */
@Composable
internal fun SeekBar(
    player: Player,
    scrubTarget: Long?,
    isPlaying: Boolean,
    positionMillis: Long,
    bufferedMillis: Long,
    durationMillis: Long?,
    chapters: List<Chapter>,
    segments: List<MediaSegment>,
    focusRequester: FocusRequester,
    downTarget: FocusRequester,
    onScrub: (forward: Boolean, repeatCount: Int) -> Unit,
    onCenter: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // 读屏在获得焦点、拖动、播放或暂停时念一次位置；跟着播放一直变的话会念个不停
    var spokenPosition by remember { mutableLongStateOf(player.currentPosition) }
    LaunchedEffect(focused, scrubTarget, isPlaying) {
        // 按住不放时等停下来再念
        if (scrubTarget != null) delay(SPOKEN_SCRUB_DELAY_MS)
        spokenPosition = scrubTarget ?: player.currentPosition
    }
    val description = stringResource(R.string.player_seek_bar)
    val spokenState = if (durationMillis == null) {
        spokenTime(spokenPosition)
    } else {
        stringResource(R.string.player_seek_bar_position, spokenTime(spokenPosition), spokenTime(durationMillis))
    }
    val colors = KoiTheme.colors
    val thumbColor = MaterialTheme.colorScheme.onSurface
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            .semantics {
                contentDescription = description
                stateDescription = spokenState
            }
            .focusRequester(focusRequester)
            .focusProperties { down = downTarget }
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> onScrub(false, event.nativeKeyEvent.repeatCount)
                    Key.DirectionRight -> onScrub(true, event.nativeKeyEvent.repeatCount)
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (event.nativeKeyEvent.repeatCount == 0) onCenter()
                    else -> return@onKeyEvent false
                }
                true
            }
            .focusable(),
    ) {
        val barHeight = (if (focused) 8.dp else 4.dp).toPx()
        val top = (size.height - barHeight) / 2
        val radius = CornerRadius(barHeight / 2)
        fun xOf(millis: Long): Float =
            if (durationMillis == null) 0f else size.width * (millis.toFloat() / durationMillis).coerceIn(0f, 1f)

        drawRoundRect(colors.progressTrack, Offset(0f, top), Size(size.width, barHeight), radius)
        drawRoundRect(colors.progressBuffered, Offset(0f, top), Size(xOf(bufferedMillis), barHeight), radius)
        drawRoundRect(colors.progressPlayed, Offset(0f, top), Size(xOf(positionMillis), barHeight), radius)
        if (durationMillis != null) {
            val gap = 2.dp.toPx()
            chapters.forEach { chapter ->
                if (chapter.startMillis > 0) {
                    drawRect(colors.videoBackground, Offset(xOf(chapter.startMillis) - gap / 2, top), Size(gap, barHeight))
                }
            }
            val markHeight = 3.dp.toPx()
            val markTop = top + barHeight + 2.dp.toPx()
            segments.forEach { segment ->
                val start = xOf(segment.startMillis)
                drawRect(colors.segmentMarker, Offset(start, markTop), Size(xOf(segment.endMillis) - start, markHeight))
            }
        }
        if (focused) {
            drawCircle(thumbColor, radius = 9.dp.toPx(), center = Offset(xOf(positionMillis), size.height / 2))
        }
    }
}

/** 把 [content] 放在下一个兄弟控件的正上方、水平方向对着 [fraction] 处，不越出左右两边。自己不占高度。 */
@Composable
internal fun AboveAnchor(fraction: Float, content: @Composable () -> Unit) {
    val gap = with(LocalDensity.current) { PREVIEW_GAP.roundToPx() }
    Layout(content = content, modifier = Modifier.fillMaxWidth()) { measurables, constraints ->
        val placeable = measurables.firstOrNull()?.measure(Constraints(maxWidth = constraints.maxWidth))
        layout(constraints.maxWidth, 0) {
            placeable ?: return@layout
            val x = (fraction * constraints.maxWidth - placeable.width / 2f).roundToInt()
                .coerceIn(0, (constraints.maxWidth - placeable.width).coerceAtLeast(0))
            placeable.place(x, -placeable.height - gap)
        }
    }
}

/**
 * 拖动预览：有缩略图时显示缩略图；没有时退而显示所在章节的图片（只是章节开头的画面），
 * 都没有就只有时间和章节名。
 */
@Composable
internal fun ScrubPreview(
    positionMillis: Long,
    chapters: List<Chapter>,
    trickplay: TrickplayInfo?,
    loadThumbnail: suspend (Int) -> ImageBitmap?,
) {
    val chapter = Chapters.at(chapters, positionMillis)
    val chapterName = chapter?.name?.takeUnless(Chapters::isGeneric)
    val chapterImage = chapter?.image?.takeIf { trickplay == null }
    Column(
        modifier = Modifier
            .then(
                if (trickplay != null || chapterImage != null) Modifier.width(PREVIEW_WIDTH) else Modifier.widthIn(max = PREVIEW_WIDTH),
            )
            .background(KoiTheme.colors.playerPanel, MaterialTheme.shapes.small)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (trickplay != null) {
            val index = TrickplayGrid.thumbnailIndex(trickplay, positionMillis)
            var thumbnail by remember(trickplay) { mutableStateOf<ImageBitmap?>(null) }
            // 换到别的缩略图时取消还没取完的那张；新的取到之前先显示旧的
            LaunchedEffect(index) { loadThumbnail(index)?.let { thumbnail = it } }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(trickplay.width.toFloat() / trickplay.height)
                    .background(KoiTheme.colors.videoBackground),
            ) {
                thumbnail?.let {
                    Image(bitmap = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        } else if (chapterImage != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(KoiTheme.colors.videoBackground),
            ) {
                NetworkImage(chapterImage, Modifier.fillMaxSize())
            }
        }
        Text(text = positionText(positionMillis), style = MaterialTheme.typography.titleSmall)
        chapterName?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 跳过按钮上的字，比如“跳过片头”。 */
@StringRes
internal fun SegmentType.skipLabelRes(): Int = when (this) {
    SegmentType.INTRO -> R.string.player_skip_intro
    SegmentType.OUTRO -> R.string.player_skip_outro
    SegmentType.RECAP -> R.string.player_skip_recap
    SegmentType.PREVIEW -> R.string.player_skip_preview
    SegmentType.COMMERCIAL -> R.string.player_skip_commercial
}

@StringRes
internal fun SegmentType.skippedLabelRes(): Int = when (this) {
    SegmentType.INTRO -> R.string.player_skipped_intro
    SegmentType.OUTRO -> R.string.player_skipped_outro
    SegmentType.RECAP -> R.string.player_skipped_recap
    SegmentType.PREVIEW -> R.string.player_skipped_preview
    SegmentType.COMMERCIAL -> R.string.player_skipped_commercial
}

/** 比如“服务器转码·设备解不了这个视频”。 */
@Composable
private fun serverStreamText(info: ServerStreamInfo): String {
    val method = stringResource(
        if (info.remux) R.string.player_server_remux else R.string.player_server_transcode,
    )
    return "$method·${stringResource(info.reason.textRes())}"
}

/** 为什么要服务器转码。 */
@StringRes
internal fun TranscodeReason.textRes(): Int = when (this) {
    TranscodeReason.CONTAINER -> R.string.player_transcode_reason_container
    TranscodeReason.VIDEO -> R.string.player_transcode_reason_video
    TranscodeReason.AUDIO -> R.string.player_transcode_reason_audio
    TranscodeReason.EXTERNAL_AUDIO -> R.string.player_transcode_reason_external_audio
    TranscodeReason.PLAYBACK_FAILED -> R.string.player_transcode_reason_playback_failed
    TranscodeReason.SLOW_DECODING -> R.string.player_transcode_reason_slow_decoding
    TranscodeReason.HDR_TO_SDR -> R.string.player_transcode_reason_hdr_to_sdr
    TranscodeReason.DECODING_CHOICE -> R.string.player_transcode_reason_decoding_choice
    TranscodeReason.QUALITY -> R.string.player_transcode_reason_quality
    TranscodeReason.BANDWIDTH -> R.string.player_transcode_reason_bandwidth
}

/** 拖动停下多久后读屏念位置，比真正跳过去的时间短。 */
private const val SPOKEN_SCRUB_DELAY_MS = 300L
