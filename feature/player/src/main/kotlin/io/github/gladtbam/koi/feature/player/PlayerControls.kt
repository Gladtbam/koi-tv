package io.github.gladtbam.koi.feature.player

import android.text.format.DateFormat
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.icons.KoiIcon
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.model.SegmentType
import io.github.gladtbam.koi.core.model.TrickplayInfo
import io.github.gladtbam.koi.core.ui.NetworkImage
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.player.engine.TranscodeReason
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** 控制栏显示时每隔多久刷新一次进度；收起后不刷新。 */
private const val PROGRESS_TICK_MS = 500L

private val PREVIEW_WIDTH = 240.dp
private val PREVIEW_GAP = 12.dp

/**
 * 上下渐隐在屏幕边缘的不透明度，和往里多延伸的距离。
 * 遮罩只压暗一点，不挡画面；亮画面上的字靠 [osdStyle] 的阴影看清。
 */
private const val EDGE_ALPHA = 0.55f
private val FADE_EXTRA = 40.dp

/** 控制栏文字阴影的不透明度和模糊半径。 */
private const val TEXT_SHADOW_ALPHA = 0.8f
private const val TEXT_SHADOW_BLUR = 8f
private const val OSD_SECONDARY_ALPHA = 0.8f

private val BUTTON_SIZE = 48.dp
private val PLAY_BUTTON_SIZE = 56.dp
private val BUTTON_GAP = 12.dp
/** 跳过片头片尾按钮和左边播放按钮之间的距离。 */
private val BUTTON_GROUP_GAP = 24.dp
private const val ICON_SCALE = 0.55f

private const val JUMP_BACK_MS = 10_000L
private const val JUMP_FORWARD_MS = 30_000L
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
    onSeekBy: (forward: Boolean, stepMillis: Long) -> Unit,
    onPreviousEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onOpenSubtitles: () -> Unit,
    onOpenAudio: () -> Unit,
    onOpenQuality: () -> Unit,
    onOpenInfo: () -> Unit,
    onOpenChapters: () -> Unit,
    activeSegment: MediaSegment?,
    onSkip: (MediaSegment) -> Unit,
    loadThumbnail: suspend (Int) -> ImageBitmap?,
    onBottomBarTop: (Float) -> Unit,
) {
    val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = PROGRESS_TICK_MS)
    val duration = progress.durationMs.takeIf { it > 0 }
    val shownPosition = scrubTarget ?: progress.currentPositionMs
    val item = state.item
    val isEpisode = item.type == MediaType.EPISODE && item.seriesName != null
    val canSwitchEpisode = item.type == MediaType.EPISODE && item.seriesId != null
    val scrim = KoiTheme.colors.playerScrim
    // 从进度条按下键先到播放暂停
    val playFocus = remember { FocusRequester() }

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
                if (isEpisode) {
                    Text(
                        text = listOfNotNull(episodeCode(item), item.name).joinToString("·"),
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
                speed = player.playbackParameters.speed,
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
            Box(modifier = Modifier.onGloballyPositioned { onBottomBarTop(it.positionInRoot().y) }) {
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
            // 按钮名字不占高度，按钮按中线对齐，大小不同也在一条线上
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(BUTTON_GAP),
            ) {
                if (canSwitchEpisode) {
                    OsdButton(KoiIcons.SkipPrevious, stringResource(R.string.player_previous_episode), onPreviousEpisode)
                }
                OsdButton(KoiIcons.Replay10, stringResource(R.string.player_back_10), { onSeekBy(false, JUMP_BACK_MS) })
                OsdButton(
                    icon = if (state.isPlaying) KoiIcons.Pause else KoiIcons.PlayArrow,
                    label = stringResource(if (state.isPlaying) R.string.player_pause else R.string.player_play),
                    onClick = onTogglePlay,
                    size = PLAY_BUTTON_SIZE,
                    modifier = Modifier.focusRequester(playFocus),
                )
                OsdButton(KoiIcons.Forward30, stringResource(R.string.player_forward_30), { onSeekBy(true, JUMP_FORWARD_MS) })
                if (canSwitchEpisode) {
                    OsdButton(KoiIcons.SkipNext, stringResource(R.string.player_next_episode), onNextEpisode)
                }
                activeSegment?.let { segment ->
                    Button(
                        onClick = { onSkip(segment) },
                        colors = ButtonDefaults.colors(
                            containerColor = KoiTheme.colors.osdButton,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        modifier = Modifier.padding(start = BUTTON_GROUP_GAP - BUTTON_GAP),
                    ) {
                        Text(stringResource(segment.type.skipLabelRes()))
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                OsdButton(KoiIcons.Subtitles, stringResource(R.string.player_subtitles), onOpenSubtitles)
                OsdButton(KoiIcons.VolumeUp, stringResource(R.string.player_audio), onOpenAudio)
                if (state.qualityOptions.size > 1) {
                    OsdButton(KoiIcons.HighQuality, stringResource(R.string.player_quality), onOpenQuality)
                }
                if (state.chapters.isNotEmpty()) {
                    OsdButton(KoiIcons.Toc, stringResource(R.string.player_chapters), onOpenChapters)
                }
                OsdButton(KoiIcons.Info, stringResource(R.string.player_info), onOpenInfo)
            }
        }
    }
}

/**
 * 从里向屏幕边缘的渐隐：靠里的一小段很快变暗，靠近边缘的大半段都够暗，亮画面上字和进度条也看得清。
 * [edgeAtTop] 为 true 时最暗的一边在上面。
 */
private fun edgeFade(scrim: Color, edgeAtTop: Boolean): Array<Pair<Float, Color>> {
    val stops = listOf(0f to 0f, 0.5f to EDGE_ALPHA * 0.6f, 1f to EDGE_ALPHA)
    val ordered = if (edgeAtTop) stops.map { (at, alpha) -> 1f - at to alpha }.reversed() else stops
    return ordered.map { (at, alpha) -> at to scrim.copy(alpha = alpha) }.toTypedArray()
}

/** 控制栏上叠在画面上的次要文字。灰字在亮画面上看不清，用略透明的白字加阴影。 */
@Composable
private fun osdSecondaryColor(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = OSD_SECONDARY_ALPHA)

/** 控制栏上的文字加一层阴影，遮罩很淡时在亮画面上也看得清。 */
@Composable
private fun osdStyle(style: TextStyle): TextStyle = style.copy(
    shadow = Shadow(
        color = KoiTheme.colors.playerScrim.copy(alpha = TEXT_SHADOW_ALPHA),
        offset = Offset(0f, 2f),
        blurRadius = TEXT_SHADOW_BLUR,
    ),
)

/** 右上角的时钟和“结束于”。时间格式跟随系统的 12/24 小时设置。 */
@Composable
private fun Clock(remainingMillis: Long?, speed: Float) {
    val context = LocalContext.current
    val format = remember(context) { DateFormat.getTimeFormat(context) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(CLOCK_TICK_MS - now % CLOCK_TICK_MS)
            now = System.currentTimeMillis()
        }
    }
    Column(horizontalAlignment = Alignment.End) {
        Text(text = format.format(Date(now)), style = osdStyle(MaterialTheme.typography.headlineMedium))
        if (remainingMillis != null) {
            val endsAt = OsdTime.endsAtMillis(now, remainingMillis, speed)
            Text(
                text = stringResource(R.string.player_ends_at, format.format(Date(endsAt))),
                style = osdStyle(MaterialTheme.typography.titleMedium),
                color = osdSecondaryColor(),
            )
        }
    }
}

/** 只有图标的按钮，获得焦点时换成填充图标，并在下面显示 [label]。名字不占宽度也不占高度，按钮之间的距离和对齐都不受影响。 */
@Composable
private fun OsdButton(
    icon: KoiIcons,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = BUTTON_SIZE,
) {
    var focused by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        IconButton(
            onClick = onClick,
            colors = IconButtonDefaults.colors(
                containerColor = KoiTheme.colors.osdButton,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            modifier = Modifier
                .size(size)
                .onFocusChanged { focused = it.isFocused },
        ) {
            KoiIcon(
                icon = icon,
                contentDescription = label,
                filled = focused,
                modifier = Modifier.size(size * ICON_SCALE),
            )
        }
        Text(
            text = label,
            style = osdStyle(MaterialTheme.typography.labelMedium),
            maxLines = 1,
            modifier = Modifier
                .zeroSizeBelow()
                .padding(top = 6.dp)
                .alpha(if (focused) 1f else 0f),
        )
    }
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
private fun SeekBar(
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
    val colors = KoiTheme.colors
    val thumbColor = MaterialTheme.colorScheme.onSurface
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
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
private fun AboveAnchor(fraction: Float, content: @Composable () -> Unit) {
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
private fun ScrubPreview(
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

/** 比如“服务器转码·设备解不了这个视频”。 */
@Composable
private fun serverStreamText(info: ServerStreamInfo): String {
    val method = stringResource(
        if (info.method == PlayMethod.TRANSCODE) R.string.player_server_transcode else R.string.player_server_remux,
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
    TranscodeReason.QUALITY -> R.string.player_transcode_reason_quality
    TranscodeReason.BANDWIDTH -> R.string.player_transcode_reason_bandwidth
}
