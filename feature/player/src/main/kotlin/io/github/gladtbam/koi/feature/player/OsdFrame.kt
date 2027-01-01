package io.github.gladtbam.koi.feature.player

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.OnVideoTextShadow
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.TrickplayInfo
import io.github.gladtbam.koi.core.ui.positionText
import kotlinx.coroutines.delay

// 控制栏里普通播放页（PlayerControls）和投屏（CastControls）一样的几块

/** 控制栏显示时每隔多久刷新一次进度；收起后不刷新。 */
internal const val PROGRESS_TICK_MS = 500L

/**
 * 上下渐隐在屏幕边缘的不透明度，和往里多延伸的距离。
 * 遮罩只压暗一点，不挡画面；亮画面上的字靠 [osdStyle] 的阴影看清。
 */
internal const val EDGE_ALPHA = 0.55f
internal val FADE_EXTRA = 40.dp

/** 控制栏上显示的进度：拖动时是拖动到的位置。 */
internal class OsdProgress(
    val positionMillis: Long,
    val bufferedMillis: Long,
    val durationMillis: Long?,
    val scrubTarget: Long?,
) {
    val remainingMillis: Long? get() = durationMillis?.let { OsdTime.remainingMillis(positionMillis, it) }
}

@OptIn(UnstableApi::class)
@Composable
internal fun rememberOsdProgress(player: Player, scrubTarget: Long?, storedMillis: () -> Long = { 0 }): OsdProgress {
    val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = PROGRESS_TICK_MS)
    // 暂停时上面的进度不更新，存储空间里的还在变多
    val stored by produceState(0L, player) {
        while (true) {
            value = storedMillis()
            delay(PROGRESS_TICK_MS)
        }
    }
    return OsdProgress(
        positionMillis = scrubTarget ?: progress.currentPositionMs,
        bufferedMillis = progress.bufferedPositionMs + stored,
        durationMillis = progress.durationMs.takeIf { it > 0 },
        scrubTarget = scrubTarget,
    )
}

/** 上下两块的摆法：顶部左边是标题 [title]，右边是时钟；底部 [bottom] 是进度条、时间和按钮。都从屏幕边缘向里渐隐。 */
@Composable
internal fun OsdFrame(
    clock: @Composable () -> Unit,
    title: @Composable ColumnScope.() -> Unit,
    bottom: @Composable ColumnScope.() -> Unit,
) {
    val scrim = KoiTheme.colors.playerScrim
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
            Column(modifier = Modifier.weight(1f), content = title)
            Spacer(modifier = Modifier.width(24.dp))
            clock()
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
            content = bottom,
        )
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

/** 控制栏左上角的一行字，放不下时省略。 */
@Composable
internal fun OsdTitle(text: String, style: TextStyle, modifier: Modifier = Modifier, secondary: Boolean = false) {
    Text(
        text = text,
        style = osdStyle(style),
        color = if (secondary) osdSecondaryColor() else MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/**
 * 进度条，下面一行是播到哪里和剩余时间；拖动时在进度条上方、对着目标位置显示预览。
 * [onTop] 报告进度条的上边缘在整个页面里的位置，字幕移到它上方，不和下面的进度条、时间、按钮重叠。
 */
@Composable
internal fun ColumnScope.OsdSeekBar(
    player: Player,
    isPlaying: Boolean,
    progress: OsdProgress,
    scrubber: Scrubber,
    focusRequester: FocusRequester,
    downTarget: FocusRequester,
    onScrub: (forward: Boolean, repeatCount: Int) -> Unit,
    onCenter: () -> Unit,
    onTop: (Float) -> Unit,
    chapters: List<Chapter> = emptyList(),
    segments: List<MediaSegment> = emptyList(),
    trickplay: TrickplayInfo? = null,
    loadThumbnail: suspend (Int) -> ImageBitmap? = { null },
) {
    Box(modifier = Modifier.onGloballyPositioned { onTop(it.positionInRoot().y) }) {
        val target = progress.scrubTarget
        val duration = progress.durationMillis
        if (target != null && duration != null) {
            AboveAnchor(fraction = (target.toFloat() / duration).coerceIn(0f, 1f)) {
                ScrubPreview(
                    positionMillis = target,
                    chapters = chapters,
                    trickplay = trickplay,
                    loadThumbnail = loadThumbnail,
                )
            }
        }
        SeekBar(
            player = player,
            scrubber = scrubber,
            isPlaying = isPlaying,
            positionMillis = progress.positionMillis,
            bufferedMillis = progress.bufferedMillis,
            durationMillis = duration,
            chapters = chapters,
            segments = segments,
            focusRequester = focusRequester,
            downTarget = downTarget,
            onScrub = onScrub,
            onCenter = onCenter,
        )
    }
    Row {
        Text(text = positionText(progress.positionMillis), style = osdStyle(MaterialTheme.typography.bodyLarge))
        Spacer(modifier = Modifier.weight(1f))
        progress.remainingMillis?.let {
            Text(
                text = stringResource(R.string.player_remaining, positionText(it)),
                style = osdStyle(MaterialTheme.typography.bodyLarge),
                color = osdSecondaryColor(),
            )
        }
    }
}

/** 快退、播放暂停、停止、快进。[onStop] 为 null 时没有停止按钮。 */
@Composable
internal fun RowScope.TransportButtons(
    wantsToPlay: Boolean,
    seekSeconds: SeekSeconds,
    playFocus: FocusRequester,
    onSeekBy: (forward: Boolean, stepMillis: Long) -> Unit,
    onTogglePlay: () -> Unit,
    onStop: (() -> Unit)?,
) {
    OsdButton(
        icon = KoiIcons.SeekBack,
        label = stringResource(R.string.player_seek_back, seekSeconds.back.toString()),
        onClick = { onSeekBy(false, seekSeconds.backMillis) },
        number = seekSeconds.back,
    )
    OsdButton(
        icon = if (wantsToPlay) KoiIcons.Pause else KoiIcons.PlayArrow,
        label = stringResource(if (wantsToPlay) R.string.player_pause else R.string.player_play),
        onClick = onTogglePlay,
        size = PLAY_BUTTON_SIZE,
        modifier = Modifier.focusRequester(playFocus),
    )
    if (onStop != null) OsdButton(KoiIcons.Stop, stringResource(R.string.player_stop), onStop)
    OsdButton(
        icon = KoiIcons.SeekForward,
        label = stringResource(R.string.player_seek_forward, seekSeconds.forward.toString()),
        onClick = { onSeekBy(true, seekSeconds.forwardMillis) },
        number = seekSeconds.forward,
    )
}
