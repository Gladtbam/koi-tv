package io.github.gladtbam.koi.feature.player.soundtest

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.player.AdjustItem
import io.github.gladtbam.koi.feature.player.R
import io.github.gladtbam.koi.feature.player.formatAudioDelay
import io.github.gladtbam.koi.feature.player.soundOutputText
import io.github.gladtbam.koi.player.engine.SpeakerOutput

/** 设置里的“声音测试”：左边逐个测试音箱、调音画同步，右边放一闪一响的短片。 */
@Composable
fun SoundTestScreen(modifier: Modifier = Modifier, viewModel: SoundTestViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    // 切到别的应用就停，不在后台出声
    LifecycleStartEffect(viewModel) { onStopOrDispose { viewModel.stop() } }
    SoundTestContent(
        state = state,
        player = playback?.player,
        onPlay = viewModel::play,
        onStartSync = viewModel::startSync,
        onStop = viewModel::stop,
        onDelayChange = viewModel::updateDelay,
        modifier = if (state.test != null) modifier.keepScreenOn() else modifier,
    )
}

@Composable
private fun SoundTestContent(
    state: SoundTestUiState,
    player: Player?,
    onPlay: (List<Speaker>) -> Unit,
    onStartSync: () -> Unit,
    onStop: () -> Unit,
    onDelayChange: ((Long) -> Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(KoiTheme.style, state.speakerOutput != null) {
        withFrameNanos { }
        firstFocus.tryRequestFocus()
    }
    val title = stringResource(R.string.sound_test_title)
    val output = state.speakerOutput?.let { outputText(state.output, it) }
    // 打开时连同输出方式一起念；测试时输出方式可能会变，标题不能跟着变
    val spoken = remember(output != null) { output }
    Surface(modifier = modifier.fillMaxSize().announced(spoken?.let { spokenList(title, it) })) {
        Row(
            modifier = Modifier.padding(
                horizontal = KoiDimens.SafeAreaHorizontal,
                vertical = KoiDimens.SafeAreaVertical,
            ),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            Column(
                // 有焦点的一项会放大，最下面留一点，不然会被滚动区域裁掉
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(text = title, style = MaterialTheme.typography.headlineMedium)
                state.speakerOutput?.let { speakers ->
                    SecondaryText(output.orEmpty())
                    SpeakerButtons(speakers.channels, state.test as? SoundTest.Speakers, onPlay, onStop, firstFocus)
                    if (speakers.channels == 2) SecondaryText(stringResource(R.string.sound_test_stereo_only))
                }
                if (state.failed) {
                    val failed = stringResource(R.string.sound_test_failed)
                    Text(
                        failed,
                        Modifier.spokenNow(failed),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                SyncControls(state, onStartSync, onStop, onDelayChange)
            }
            SyncPicture(
                player.takeIf { state.test == SoundTest.Sync },
                Modifier.weight(1f).align(Alignment.CenterVertically),
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SpeakerButtons(
    channels: Int,
    test: SoundTest.Speakers?,
    onPlay: (List<Speaker>) -> Unit,
    onStop: () -> Unit,
    firstFocus: FocusRequester,
) {
    val speakers = speakersOf(channels)
    val playingAll = test != null && test.speakers.size > 1
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
            onClick = { if (playingAll) onStop() else onPlay(speakers) },
            modifier = Modifier.focusRequester(firstFocus),
        ) {
            Text(stringResource(if (playingAll) R.string.sound_test_stop else R.string.sound_test_all))
        }
        speakers.forEach { speaker ->
            FilterChip(selected = test?.current == speaker, onClick = { onPlay(listOf(speaker)) }) {
                Text(stringResource(speaker.nameRes()))
            }
        }
    }
}

@Composable
private fun SyncControls(
    state: SoundTestUiState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onDelayChange: ((Long) -> Long) -> Unit,
) {
    val syncing = state.test == SoundTest.Sync
    SecondaryText(stringResource(R.string.sound_test_sync_detail), Modifier.padding(top = 16.dp))
    Button(onClick = if (syncing) onStop else onStart) {
        Text(stringResource(if (syncing) R.string.sound_test_stop else R.string.sound_test_start))
    }
    // 开始前不知道声音会从哪个设备出来，不能调
    AdjustItem(
        title = stringResource(R.string.player_audio_sync),
        hint = when {
            !syncing -> stringResource(R.string.sound_test_sync_start_first)
            state.delayMillis == 0L -> stringResource(R.string.player_audio_sync_hint)
            else -> stringResource(R.string.player_audio_sync_hint_reset, soundOutputText(state.output))
        },
        value = stringResource(R.string.player_delay_value, formatAudioDelay(state.delayMillis)),
        onAdjust = if (syncing) ({ direction, _ -> onDelayChange { it + direction * STEP_MS } }) else null,
        onReset = { if (syncing) onDelayChange { 0 } },
    )
}

/** 一闪一响的短片；没在放时写着怎么用。 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun SyncPicture(player: Player?, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().aspectRatio(16f / 9f).background(KoiTheme.colors.videoBackground),
        contentAlignment = Alignment.Center,
    ) {
        if (player != null) {
            PlayerSurface(player, surfaceType = SURFACE_TYPE_SURFACE_VIEW, modifier = Modifier.fillMaxSize())
        } else {
            Text(
                text = stringResource(R.string.sound_test_picture),
                modifier = Modifier.padding(24.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                color = KoiTheme.colors.playerTextSecondary,
            )
        }
    }
}

@Composable
private fun SecondaryText(text: String, modifier: Modifier = Modifier) = Text(
    text = text,
    modifier = modifier,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun outputText(output: SoundOutput, speakers: SpeakerOutput): String {
    val channels = when {
        speakers.dolbyDigital -> stringResource(R.string.sound_test_output_dolby)
        speakers.channels == 8 -> "7.1"
        speakers.channels == 6 -> "5.1"
        else -> stringResource(R.string.player_info_stereo)
    }
    return if (output == SoundOutput.UNKNOWN) {
        stringResource(R.string.sound_test_channels, channels)
    } else {
        stringResource(R.string.sound_test_output, soundOutputText(output), channels)
    }
}

@StringRes
private fun Speaker.nameRes(): Int = when (this) {
    Speaker.LEFT -> R.string.sound_test_left
    Speaker.CENTER -> R.string.sound_test_center
    Speaker.RIGHT -> R.string.sound_test_right
    Speaker.RIGHT_SURROUND -> R.string.sound_test_right_surround
    Speaker.RIGHT_BACK -> R.string.sound_test_right_back
    Speaker.LEFT_BACK -> R.string.sound_test_left_back
    Speaker.LEFT_SURROUND -> R.string.sound_test_left_surround
    Speaker.SUBWOOFER -> R.string.sound_test_subwoofer
}

/** 比播放页的一档细：这里看得出更小的差别。 */
private const val STEP_MS = 10L
