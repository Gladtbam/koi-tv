package io.github.gladtbam.koi.feature.player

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import androidx.tv.material3.Button
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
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
import kotlin.math.roundToInt

/** 控制栏显示时每隔多久刷新一次进度；收起后不刷新。 */
private const val PROGRESS_TICK_MS = 500L

private val PREVIEW_WIDTH = 240.dp
private val PREVIEW_GAP = 12.dp

/**
 * 控制栏：顶部是标题，底部是进度条、时间和按钮。
 * 打开时焦点在进度条上，左右键快进快退，下键到按钮。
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
    onOpenTracks: () -> Unit,
    onOpenQuality: () -> Unit,
    onOpenInfo: () -> Unit,
    onOpenChapters: () -> Unit,
    activeSegment: MediaSegment?,
    onSkip: (MediaSegment) -> Unit,
    loadThumbnail: suspend (Int) -> ImageBitmap?,
) {
    val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = PROGRESS_TICK_MS)
    val duration = progress.durationMs.takeIf { it > 0 }
    val shownPosition = scrubTarget ?: progress.currentPositionMs
    val item = state.item

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(KoiTheme.colors.playerScrim)
                .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical),
        ) {
            val isEpisode = item.type == MediaType.EPISODE && item.seriesName != null
            Text(
                text = if (isEpisode) item.seriesName.orEmpty() else item.name,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isEpisode) {
                Text(
                    text = listOfNotNull(episodeCode(item), item.name).joinToString("·"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            state.serverStream?.let {
                Text(
                    text = serverStreamText(it),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Spacer(modifier = Modifier.weight(1f))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(KoiTheme.colors.playerScrim)
                .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box {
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
                    onScrub = onScrub,
                    onCenter = onSeekBarCenter,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (duration != null) {
                        "${positionText(shownPosition)} / ${positionText(duration)}"
                    } else {
                        positionText(shownPosition)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(modifier = Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    activeSegment?.let { segment ->
                        Button(onClick = { onSkip(segment) }) {
                            Text(stringResource(segment.type.skipLabelRes()))
                        }
                    }
                    IconButton(onClick = onTogglePlay) {
                        Icon(
                            imageVector = if (state.isPlaying) PlayerIcons.Pause else PlayerIcons.Play,
                            contentDescription = stringResource(
                                if (state.isPlaying) R.string.player_pause else R.string.player_play,
                            ),
                        )
                    }
                    Button(onClick = onOpenTracks) {
                        Text(stringResource(R.string.player_tracks))
                    }
                    if (state.qualityOptions.size > 1) {
                        Button(onClick = onOpenQuality) {
                            Text(stringResource(R.string.player_quality))
                        }
                    }
                    if (state.chapters.isNotEmpty()) {
                        Button(onClick = onOpenChapters) {
                            Text(stringResource(R.string.player_chapters))
                        }
                    }
                    Button(onClick = onOpenInfo) {
                        Text(stringResource(R.string.player_info))
                    }
                }
            }
        }
    }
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
