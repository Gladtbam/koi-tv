package io.github.gladtbam.koi.feature.player

import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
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
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.player.engine.TranscodeReason

/** 控制栏显示时每隔多久刷新一次进度；收起后不刷新。 */
private const val PROGRESS_TICK_MS = 500L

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
    onOpenInfo: () -> Unit,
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
            SeekBar(
                positionMillis = shownPosition,
                bufferedMillis = progress.bufferedPositionMs,
                durationMillis = duration,
                focusRequester = seekBarFocus,
                onScrub = onScrub,
                onCenter = onSeekBarCenter,
            )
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
                    Button(onClick = onOpenInfo) {
                        Text(stringResource(R.string.player_info))
                    }
                }
            }
        }
    }
}

/** 进度条。获得焦点时变粗并显示圆点，左右键拖动，确认键立即跳转。 */
@Composable
private fun SeekBar(
    positionMillis: Long,
    bufferedMillis: Long,
    durationMillis: Long?,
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
        if (focused) {
            drawCircle(thumbColor, radius = 9.dp.toPx(), center = Offset(xOf(positionMillis), size.height / 2))
        }
    }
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
}
