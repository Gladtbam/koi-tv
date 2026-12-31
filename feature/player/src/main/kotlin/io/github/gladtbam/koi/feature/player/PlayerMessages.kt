package io.github.gladtbam.koi.feature.player

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.RemoteKeyHelp
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.ui.LocalServerDown
import io.github.gladtbam.koi.core.ui.MediaNumbers
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.RemoteKeyHelpCard
import io.github.gladtbam.koi.core.ui.RetryWhenReconnected
import io.github.gladtbam.koi.core.ui.StatusAction
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.TrackText
import io.github.gladtbam.koi.core.ui.audioTrackText
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.loadErrorText
import io.github.gladtbam.koi.core.ui.remoteKeyHelpSpeech
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.streamQualityText
import io.github.gladtbam.koi.core.ui.subtitleTrackText

/** 第一次播放时盖在画面上的按键说明。 */
@Composable
internal fun KeyHelpOverlay(rows: List<RemoteKeyHelp>, seekSeconds: SeekSeconds) {
    val hint = stringResource(R.string.player_key_help_hint)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KoiTheme.colors.pauseScrim)
            .spokenNow(remoteKeyHelpSpeech(rows, seekSeconds, hint))
            .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        RemoteKeyHelpCard(rows, seekSeconds, hint)
    }
}

/** 手机发来的消息，盖在所有内容上面。 */
@Composable
internal fun RemoteMessageCard(message: RemoteMessage, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .widthIn(max = 640.dp)
            .spokenNow(spokenList(message.header, message.text))
            .background(KoiTheme.colors.playerPanel, RoundedCornerShape(8.dp))
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        message.header?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
        Text(message.text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
@ReadOnlyComposable
private fun TrackText.full(): String = joinWithDot(listOfNotNull(headline, supporting))

@Composable
internal fun keyFeedbackText(feedback: KeyFeedback, status: PlaybackStatus, subtitleDelayMillis: Long = 0): String =
    when (feedback) {
        // 同语言的轨道常有好几条，名字后面带上格式、声道这些
        is KeyFeedback.Subtitle -> stringResource(
            R.string.player_key_subtitle,
            status.subtitleOptions.firstOrNull { it.track.index == feedback.index }
                ?.let { subtitleTrackText(it.track).full() }
                ?: stringResource(R.string.player_subtitles_off),
        )
        is KeyFeedback.Audio -> stringResource(
            R.string.player_key_audio,
            status.audioOptions.firstOrNull { it.track.index == feedback.index }?.let {
                audioTrackText(it.track).full()
            }.orEmpty(),
        )
        is KeyFeedback.SubtitleDelay -> stringResource(
            R.string.player_key_subtitle_delay,
            stringResource(R.string.player_delay_value, formatSubtitleDelay(subtitleDelayMillis)),
        )
        is KeyFeedback.NightMode -> stringResource(
            if (feedback.enabled) R.string.player_key_night_mode_on else R.string.player_key_night_mode_off,
        )
    }

/** 进入片头、片尾等片段时，或者自动跳过之后，右下角的半透明小提示：[text] 是什么事，[hint] 是按哪个键。 */
@Composable
internal fun SkipPrompt(text: String, hint: String, modifier: Modifier = Modifier, spoken: String = text) {
    // 半透明的小提示，不挡画面；和控制栏的按钮一样的底色
    Row(
        modifier = modifier
            .spokenNow(spokenList(spoken, hint))
            .background(KoiTheme.colors.osdButton, RoundedCornerShape(percent = 50))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = hint,
            style = MaterialTheme.typography.labelSmall,
            color = KoiTheme.colors.playerTextSecondary,
        )
    }
}

/** 播放页自己给的提示 [notice] 怎么说。 */
@Composable
internal fun noticeText(notice: PlayerNotice, state: PlayerUiState.Ready): String = when (notice) {
    PlayerNotice.NO_NEXT ->
        stringResource(
            if (state.item.type == MediaType.EPISODE) R.string.player_no_next_episode else R.string.player_no_next_item,
        )
    PlayerNotice.NO_PREVIOUS ->
        stringResource(
            if (state.item.type == MediaType.EPISODE) {
                R.string.player_no_previous_episode
            } else {
                R.string.player_no_previous_item
            },
        )
    PlayerNotice.LOOKUP_FAILED -> stringResource(R.string.player_episode_lookup_failed)
    PlayerNotice.QUEUED_NEXT -> stringResource(R.string.player_queued_next)
    PlayerNotice.QUEUED_LAST -> stringResource(R.string.player_queued_last)
    PlayerNotice.QUEUE_LOCKED_IN_GROUP -> stringResource(R.string.player_queue_locked)
    PlayerNotice.QUEUE_ITEM_SKIPPED -> stringResource(R.string.player_queue_item_skipped)
    PlayerNotice.BANDWIDTH_LOWERED -> stringResource(
        R.string.player_bandwidth_lowered,
        state.bandwidth?.let { MediaNumbers.bitrate(it) }.orEmpty(),
        streamQualityText(state.quality),
    )
    PlayerNotice.SLOW_DECODING_TRANSCODED -> stringResource(R.string.player_slow_decoding_transcoded)
    PlayerNotice.CONNECTIONS_REFUSED -> stringResource(R.string.player_connections_refused)
    PlayerNotice.SLOW_DECODING -> stringResource(R.string.player_slow_decoding)
    PlayerNotice.SUBTITLE_DOWNLOADED -> stringResource(R.string.player_subtitle_downloaded)
    PlayerNotice.NO_SUBTITLE_LINE -> stringResource(R.string.player_no_subtitle_line)
    PlayerNotice.SUBTITLE_ADDED -> stringResource(R.string.player_subtitle_added_notice)
    PlayerNotice.SPEED_LOCKED_IN_GROUP -> stringResource(R.string.player_speed_locked)
    PlayerNotice.CHILD_LOCK_OFF -> stringResource(R.string.player_child_lock_off)
    PlayerNotice.FRAME_STEP_IN_GROUP -> stringResource(R.string.player_frame_step_locked)
    PlayerNotice.HANDOVER_IN_GROUP -> stringResource(R.string.player_handover_in_group)
    PlayerNotice.HANDOVER_FAILED -> stringResource(R.string.player_handover_failed)
    PlayerNotice.HEADPHONES_DISCONNECTED -> stringResource(R.string.player_headphones_disconnected)
    PlayerNotice.NIGHT_BEGAN -> stringResource(R.string.player_night_began)
    PlayerNotice.NIGHT_ENDED -> stringResource(R.string.player_night_ended)
    PlayerNotice.SCREENSHOT_SAVED -> stringResource(R.string.player_screenshot_saved)
    PlayerNotice.SCREENSHOT_REFUSED -> stringResource(R.string.player_screenshot_refused)
    PlayerNotice.SCREENSHOT_FAILED -> stringResource(R.string.player_screenshot_failed)
    PlayerNotice.SWITCH_FAILED -> stringResource(
        when {
            state.switchError == ServerError.TRANSCODE_NOT_ALLOWED -> R.string.player_switch_failed_not_allowed
            state.switchError?.isUnreachable == true -> R.string.player_switch_failed_unreachable
            else -> R.string.player_switch_failed
        },
    )
}

/** 浮在画面上的一句提示。 */
@Composable
internal fun PlayerHint(text: String, modifier: Modifier = Modifier) = HintCard(modifier.spokenNow(text)) {
    Text(text = text, style = MaterialTheme.typography.bodyLarge)
}

/** 睡眠定时到时间前的倒数。每秒变一次，读屏只在出现时和剩 30 秒、10 秒时念。 */
@Composable
internal fun SleepPrompt(seconds: Int, modifier: Modifier = Modifier) {
    val first = remember { seconds }
    val spoken = spokenCountdown(first, seconds)
    HintCard(modifier.spokenNow(pluralStringResource(R.plurals.player_sleep_prompt, spoken, spoken))) {
        Text(
            pluralStringResource(R.plurals.player_sleep_prompt, seconds, seconds),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** 从 [first] 秒倒数到 [now] 秒时，读屏最近一次该念的秒数。 */
internal fun spokenCountdown(first: Int, now: Int): Int = SPOKEN_SECONDS.lastOrNull { it in now..<first } ?: first

private val SPOKEN_SECONDS = listOf(30, 10)

/** 提示的底色和边距。 */
@Composable
internal fun HintCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .background(KoiTheme.colors.playerPanel, RoundedCornerShape(8.dp))
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) { content() }
}

/**
 * [networkMessage] 是网络出错时怎么说，投屏的视频和登录的服务器没有关系，说法不同。
 * 连不上服务器时，恢复以后自动重试，见 [RetryWhenReconnected]。
 */
@Composable
internal fun ErrorOverlay(
    error: PlayerError,
    onRetry: () -> Unit,
    onExit: () -> Unit,
    @StringRes networkMessage: Int = R.string.player_error_network,
) {
    val disconnected = error is PlayerError.Playback && error.kind == PlaybackErrorKind.NETWORK
    val loadError = (error as? PlayerError.Load)?.error ?: ServerError.UNREACHABLE.takeIf { disconnected }
    loadError?.let { RetryWhenReconnected(it, onRetry) }
    val message = when (error) {
        is PlayerError.Load -> error.error.loadErrorText()
        PlayerError.NoMedia -> stringResource(R.string.player_error_no_media)
        is PlayerError.Playback -> listOfNotNull(
            when {
                !disconnected -> stringResource(error.kind.messageRes())
                // 服务器说过自己要重启，不说成网络有问题
                LocalServerDown.current != null -> ServerError.UNREACHABLE.loadErrorText()
                else -> stringResource(networkMessage)
            },
            error.transcodeError?.afterPlaybackErrorText(error.kind),
            stringResource(R.string.player_error_code, error.codeName),
        ).joinToString("\n")
    }
    StatusMessage(
        text = message,
        modifier = Modifier
            .background(KoiTheme.colors.playerScrim)
            // 焦点在一组控件里时 Compose 把返回键当作“焦点移出这一组”，下面不让移出，返回键就被吃掉了：在这里接住
            .onPreviewKeyEvent { event ->
                if (event.key != Key.Back) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyUp && !event.nativeKeyEvent.isCanceled) onExit()
                true
            }
            // 出错时控制栏可能还开着、在这一层下面：焦点不能移出这一层跑到它上面去
            // this.onExit：同名的参数 onExit 会挡住焦点属性
            .focusProperties { this.onExit = { cancelFocusChange() } }
            .focusGroup(),
        primaryAction = if (error == PlayerError.NoMedia) {
            null
        } else {
            StatusAction(
                stringResource(UiR.string.ui_retry),
                onRetry,
            )
        },
        secondaryAction = StatusAction(stringResource(R.string.player_back), onExit),
    )
}

/** 直接播放出错后才发现服务器也帮不上。解码出错时上一句已经说了设备解不了，这里不再重复。 */
@Composable
private fun ServerError.afterPlaybackErrorText(kind: PlaybackErrorKind): String = when {
    kind != PlaybackErrorKind.DECODER -> loadErrorText()
    this == ServerError.TRANSCODE_NOT_ALLOWED -> stringResource(R.string.player_error_transcode_not_allowed)
    this == ServerError.TRANSCODE_UNAVAILABLE -> stringResource(R.string.player_error_transcode_unavailable)
    else -> loadErrorText()
}

private fun PlaybackErrorKind.messageRes(): Int = when (this) {
    PlaybackErrorKind.NETWORK -> R.string.player_error_network
    PlaybackErrorKind.READ -> R.string.player_error_read
    PlaybackErrorKind.FILE -> R.string.player_error_file
    PlaybackErrorKind.DECODER -> R.string.player_error_decoder
    PlaybackErrorKind.AUDIO_OUTPUT -> R.string.player_error_audio_output
    PlaybackErrorKind.UNKNOWN -> R.string.player_error_unknown
}
