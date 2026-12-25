package io.github.gladtbam.koi.feature.player.cast

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.feature.player.AboveAnchor
import io.github.gladtbam.koi.feature.player.BUTTON_GAP
import io.github.gladtbam.koi.feature.player.Clock
import io.github.gladtbam.koi.feature.player.FADE_EXTRA
import io.github.gladtbam.koi.feature.player.OsdButton
import io.github.gladtbam.koi.feature.player.OsdTime
import io.github.gladtbam.koi.feature.player.PLAY_BUTTON_SIZE
import io.github.gladtbam.koi.feature.player.PROGRESS_TICK_MS
import io.github.gladtbam.koi.feature.player.R
import io.github.gladtbam.koi.feature.player.ScrubPreview
import io.github.gladtbam.koi.feature.player.SeekBar
import io.github.gladtbam.koi.feature.player.SidePanel
import io.github.gladtbam.koi.feature.player.edgeFade
import io.github.gladtbam.koi.feature.player.osdSecondaryColor
import io.github.gladtbam.koi.feature.player.osdStyle

/** 投屏的控制栏，样子和操作都和 PlayerControls 一样，只有快退快进、播放暂停、停止、字幕和音轨。 */
@OptIn(UnstableApi::class)
@Composable
internal fun CastControls(
    state: CastUiState,
    player: Player,
    scrubTarget: Long?,
    seekBarFocus: FocusRequester,
    onScrub: (forward: Boolean, repeatCount: Int) -> Unit,
    onSeekBarCenter: () -> Unit,
    onTogglePlay: () -> Unit,
    onStop: () -> Unit,
    seekSeconds: SeekSeconds,
    onSeekBy: (forward: Boolean, stepMillis: Long) -> Unit,
    onOpenPanel: (SidePanel) -> Unit,
    onBottomBarTop: (Float) -> Unit,
) {
    val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = PROGRESS_TICK_MS)
    val duration = progress.durationMs.takeIf { it > 0 }
    val shownPosition = scrubTarget ?: progress.currentPositionMs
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
                    text = state.title ?: stringResource(R.string.player_cast),
                    style = osdStyle(MaterialTheme.typography.headlineMedium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (state.title != null) {
                    Text(
                        text = stringResource(R.string.player_cast),
                        style = osdStyle(MaterialTheme.typography.titleMedium),
                        color = osdSecondaryColor(),
                        maxLines = 1,
                    )
                }
            }
            Spacer(modifier = Modifier.width(24.dp))
            Clock(remainingMillis = duration?.let { OsdTime.remainingMillis(shownPosition, it) }, speed = 1f, sleepTimer = null)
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
            Box(modifier = Modifier.onGloballyPositioned { onBottomBarTop(it.positionInRoot().y) }) {
                if (scrubTarget != null && duration != null) {
                    AboveAnchor(fraction = (scrubTarget.toFloat() / duration).coerceIn(0f, 1f)) {
                        ScrubPreview(positionMillis = scrubTarget, chapters = emptyList(), trickplay = null, loadThumbnail = { null })
                    }
                }
                SeekBar(
                    player = player,
                    scrubTarget = scrubTarget,
                    isPlaying = state.isPlaying,
                    positionMillis = shownPosition,
                    bufferedMillis = progress.bufferedPositionMs,
                    durationMillis = duration,
                    chapters = emptyList(),
                    segments = emptyList(),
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(BUTTON_GAP),
            ) {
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
                Spacer(modifier = Modifier.weight(1f))
                if (state.subtitleOptions.isNotEmpty()) {
                    OsdButton(KoiIcons.Subtitles, stringResource(R.string.player_subtitles), { onOpenPanel(SidePanel.Subtitles) })
                }
                if (state.audioOptions.isNotEmpty()) {
                    OsdButton(KoiIcons.VolumeUp, stringResource(R.string.player_audio), { onOpenPanel(SidePanel.Audio) })
                }
            }
        }
    }
}
