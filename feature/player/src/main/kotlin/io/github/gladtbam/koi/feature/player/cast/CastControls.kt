package io.github.gladtbam.koi.feature.player.cast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.media3.common.Player
import androidx.tv.material3.MaterialTheme
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.loopsAround
import io.github.gladtbam.koi.feature.player.BUTTON_GAP
import io.github.gladtbam.koi.feature.player.Clock
import io.github.gladtbam.koi.feature.player.OsdButton
import io.github.gladtbam.koi.feature.player.OsdFrame
import io.github.gladtbam.koi.feature.player.OsdSeekBar
import io.github.gladtbam.koi.feature.player.OsdTitle
import io.github.gladtbam.koi.feature.player.R
import io.github.gladtbam.koi.feature.player.Scrubber
import io.github.gladtbam.koi.feature.player.SidePanel
import io.github.gladtbam.koi.feature.player.TransportButtons
import io.github.gladtbam.koi.feature.player.rememberOsdProgress

/** 投屏的控制栏，样子和操作都和 PlayerControls 一样，只有快退快进、播放暂停、停止、字幕和音轨。 */
@Composable
internal fun CastControls(
    state: CastUiState,
    player: Player,
    scrubber: Scrubber,
    seekBarFocus: FocusRequester,
    onScrub: (forward: Boolean, repeatCount: Int) -> Unit,
    onSeekBarCenter: () -> Unit,
    onTogglePlay: () -> Unit,
    onStop: () -> Unit,
    seekSeconds: SeekSeconds,
    onSeekBy: (forward: Boolean, stepMillis: Long) -> Unit,
    onOpenPanel: (SidePanel) -> Unit,
    onBottomBarTop: (Float) -> Unit,
    belowClock: @Composable () -> Unit = {},
) {
    val progress = rememberOsdProgress(player, scrubber.target)
    val simple = LocalInterfaceEffects.current.simple
    // 从进度条按下键先到播放暂停
    val playFocus = remember { FocusRequester() }
    OsdFrame(
        clock = { Clock(progress.remainingMillis, speed = 1f, sleepTimer = null, belowClock) },
        title = {
            val cast = stringResource(R.string.player_cast)
            OsdTitle(state.title ?: cast, MaterialTheme.typography.headlineMedium)
            if (state.title != null) OsdTitle(cast, MaterialTheme.typography.titleMedium, secondary = true)
        },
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
                onTop = onBottomBarTop,
            )
            Row(
                modifier = Modifier.fillMaxWidth().loopsAround(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(BUTTON_GAP),
            ) {
                TransportButtons(
                    state.wantsToPlay,
                    seekSeconds,
                    playFocus,
                    onSeekBy,
                    onTogglePlay,
                    onStop.takeUnless { simple },
                )
                Spacer(modifier = Modifier.weight(1f))
                if (state.subtitleOptions.isNotEmpty() && !simple) {
                    OsdButton(
                        KoiIcons.Subtitles,
                        stringResource(UiR.string.ui_control_subtitles),
                        { onOpenPanel(SidePanel.Subtitles) },
                    )
                }
                if (state.audioOptions.isNotEmpty() && !simple) {
                    OsdButton(
                        KoiIcons.VolumeUp,
                        stringResource(UiR.string.ui_control_audio),
                        { onOpenPanel(SidePanel.Audio) },
                    )
                }
            }
        },
    )
}
