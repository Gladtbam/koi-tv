package io.github.gladtbam.koi.feature.player.cast

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.data.cjkVariant
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.ui.SidePanelWidth
import io.github.gladtbam.koi.core.ui.TrackText
import io.github.gladtbam.koi.core.ui.audioTrackText
import io.github.gladtbam.koi.core.ui.isScreenReaderOn
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.spokenAs
import io.github.gladtbam.koi.core.ui.subtitleTrackText
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.player.CONTROLS_TIMEOUT_MS
import io.github.gladtbam.koi.feature.player.EXIT_CONFIRM_WINDOW_MS
import io.github.gladtbam.koi.feature.player.ErrorOverlay
import io.github.gladtbam.koi.feature.player.KEY_FEEDBACK_MS
import io.github.gladtbam.koi.feature.player.KeepScreenOn
import io.github.gladtbam.koi.feature.player.NO_AUDIO_NOTICE_MS
import io.github.gladtbam.koi.feature.player.OnVideoPanelTheme
import io.github.gladtbam.koi.feature.player.PlayerHint
import io.github.gladtbam.koi.feature.player.PlayerOverlays
import io.github.gladtbam.koi.feature.player.R
import io.github.gladtbam.koi.feature.player.SCRUB_COMMIT_DELAY_MS
import io.github.gladtbam.koi.feature.player.SPOKEN_CONTROLS_TIMEOUT_MS
import io.github.gladtbam.koi.feature.player.Scrubber
import io.github.gladtbam.koi.feature.player.SidePanel
import io.github.gladtbam.koi.feature.player.SingleChoicePanel
import io.github.gladtbam.koi.feature.player.Spinner
import io.github.gladtbam.koi.feature.player.SubtitleOption
import io.github.gladtbam.koi.feature.player.VideoLayer
import io.github.gladtbam.koi.feature.player.VideoViews
import io.github.gladtbam.koi.feature.player.hasNoPlayableAudio
import io.github.gladtbam.koi.feature.player.toInput
import io.github.gladtbam.koi.player.engine.KoiPlayback
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** 投屏的播放页：画面和普通播放页一样，控制栏只留投屏用得上的。 */
@Composable
internal fun CastPlayerScreen(viewModel: CastViewModel, onExit: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val reconnecting by viewModel.reconnecting.collectAsStateWithLifecycle()
    LaunchedEffect(state.finished) {
        if (state.finished) onExit()
    }
    // 播放页不在 Surface 里，文字默认是黑色，在这里统一设成浅色
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Box(modifier = Modifier.fillMaxSize().background(KoiTheme.colors.videoBackground)) {
            // 控制栏底部的上边缘；控制栏收起时为 null。字幕让开这一块
            var controlsTop by remember { mutableStateOf<Float?>(null) }
            val videoViews = remember { VideoViews() }
            val current = playback
            if (current == null) {
                BackHandler(onBack = onExit)
                Spinner(Modifier.align(Alignment.Center))
            } else {
                VideoLayer(
                    playback = current,
                    views = videoViews,
                    subtitleVariant = state.subtitleOptions.firstOrNull { it.track.index == state.selectedSubtitle }?.track?.cjkVariant(),
                    textStyle = settings.textSubtitleStyle,
                    brightnessPercent = settings.subtitleLook.brightnessPercent,
                    pictureSize = PictureSize.ORIGINAL,
                    subtitlesInBlackBar = settings.subtitlesInBlackBar,
                    controlsTop = controlsTop,
                )
                // 换了播放器，界面状态跟着重来
                key(current) {
                    CastContent(state, current, viewModel, settings, reconnecting, onControlsTopChange = { controlsTop = it }, onExit)
                }
            }
        }
    }
}

/** 盖在画面上的一切：控制栏、面板、提示，还有按键。 */
@Composable
private fun CastContent(
    state: CastUiState,
    playback: KoiPlayback,
    actions: CastActions,
    settings: PlaybackSettings,
    reconnecting: Boolean,
    onControlsTopChange: (Float?) -> Unit,
    onExit: () -> Unit,
) {
    val player = playback.player
    // 刚打开时显示一会儿控制栏，看得到投来的是什么
    val overlays = remember { PlayerOverlays().apply { controls = true } }
    val scrubber = remember { Scrubber(player, actions::seekTo) }
    val rootFocus = remember { FocusRequester() }
    val seekBarFocus = remember { FocusRequester() }
    var feedback by remember { mutableStateOf<CastKeyFeedback?>(null) }
    // 每次按键加一，用来重新计算收起控制栏的时间
    var interactions by remember { mutableIntStateOf(0) }

    val bindings = remember(settings.remoteKeyBindings, settings.remoteLongPressBindings) {
        RemoteKeyBindings.resolveAll(settings.remoteKeyBindings, settings.remoteLongPressBindings)
    }
    val currentState by rememberUpdatedState(state)
    val currentBindings by rememberUpdatedState(bindings)
    val currentSeekSeconds by rememberUpdatedState(settings.seekSeconds)
    val currentOnExit by rememberUpdatedState(onExit)
    val keys = remember {
        CastKeys(
            state = { currentState },
            bindings = { currentBindings },
            seekSeconds = { currentSeekSeconds },
            durationMillis = { player.duration },
            actions = actions,
            overlays = overlays,
            scrubber = scrubber,
            onExit = { currentOnExit() },
            onFeedback = { feedback = it },
        )
    }

    KeepScreenOn(state.isPlaying)
    HideOverlays(state, overlays, scrubber, interactions)
    LaunchedEffect(feedback) {
        if (feedback != null) {
            delay(KEY_FEEDBACK_MS)
            feedback = null
        }
    }
    val noAudioNotice by produceState(false) {
        snapshotFlow { currentState.isPlaying && hasNoPlayableAudio(currentState.audioOptions) }.first { it }
        value = true
        delay(NO_AUDIO_NOTICE_MS)
        value = false
    }
    LaunchedEffect(overlays.controls, overlays.panel != null, state.error) {
        // 等一帧，让控件先挂上焦点请求器
        withFrameNanos { }
        when {
            state.error != null -> Unit
            overlays.controls -> seekBarFocus.tryRequestFocus()
            overlays.panel == null -> rootFocus.tryRequestFocus()
        }
    }
    BackHandler(onBack = keys::onBack)

    val title = state.title ?: stringResource(R.string.player_cast)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(rootFocus)
            // 上面有别的内容时不能有文字，不然读屏会把焦点从面板拉回画面
            .then(if (overlays.takesFocus || state.error != null) Modifier else Modifier.spokenAs(title))
            .onPreviewKeyEvent { event ->
                interactions++
                event.toInput()?.let(keys::onPreviewKey) == true
            }
            .onKeyEvent { event -> event.toInput()?.let(keys::onKey) == true }
            .focusable(),
    ) {
        if (overlays.controls && overlays.panel == null) {
            CastControls(
                state = state,
                player = player,
                scrubTarget = scrubber.target,
                seekBarFocus = seekBarFocus,
                onScrub = keys::scrub,
                onSeekBarCenter = { if (scrubber.target != null) scrubber.commit() else actions.togglePlay() },
                onTogglePlay = actions::togglePlay,
                onStop = onExit,
                seekSeconds = settings.seekSeconds,
                onSeekBy = scrubber::seekBy,
                onOpenPanel = overlays::openPanel,
                onBottomBarTop = onControlsTopChange,
            )
            DisposableEffect(Unit) { onDispose { onControlsTopChange(null) } }
        }
        if (state.isBuffering && state.error == null) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Spinner()
                if (reconnecting) PlayerHint(stringResource(R.string.player_reconnecting))
            }
        }
        TrackPanels(state, overlays.panel, actions)
        val hints = listOfNotNull(
            stringResource(R.string.player_exit_hint).takeIf { overlays.exitArmed },
            stringResource(R.string.player_no_audio).takeIf { noAudioNotice },
            feedback?.let { feedbackText(it, state) },
        )
        if (hints.isNotEmpty() && state.error == null) {
            Column(
                modifier = when {
                    // 面板占着右边，提示放在左边剩下的地方
                    overlays.panel != null ->
                        Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = KoiDimens.SafeAreaVertical, end = SidePanelWidth)
                    overlays.controls -> Modifier.align(Alignment.Center)
                    else -> Modifier.align(Alignment.TopCenter).padding(top = KoiDimens.SafeAreaVertical)
                },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                hints.forEach { PlayerHint(it) }
            }
        }
        state.error?.let {
            ErrorOverlay(it, onRetry = actions::retry, onExit = onExit, networkMessage = R.string.player_cast_error_network)
        }
    }
}

/** 过一会儿没按键就收起控制栏，拖动停下来后跳过去。 */
@Composable
private fun HideOverlays(state: CastUiState, overlays: PlayerOverlays, scrubber: Scrubber, interactions: Int) {
    LaunchedEffect(scrubber.target) {
        if (scrubber.target != null) {
            delay(SCRUB_COMMIT_DELAY_MS)
            scrubber.commit()
        }
    }
    val screenReaderOn = isScreenReaderOn()
    LaunchedEffect(overlays.controls, state.isPlaying, scrubber.target, interactions) {
        if (overlays.controls && state.isPlaying && scrubber.target == null) {
            delay(if (screenReaderOn) SPOKEN_CONTROLS_TIMEOUT_MS else CONTROLS_TIMEOUT_MS)
            overlays.controls = false
        }
    }
    LaunchedEffect(overlays.exitArmed) {
        if (overlays.exitArmed) {
            delay(EXIT_CONFIRM_WINDOW_MS)
            overlays.exitArmed = false
        }
    }
}

/** 字幕面板里的一项；[option] 为 null 是关闭字幕。 */
private data class SubtitleItem(val option: SubtitleOption?)

@Composable
private fun BoxScope.TrackPanels(state: CastUiState, panel: SidePanel?, actions: CastActions) = OnVideoPanelTheme {
    val end = Modifier.align(Alignment.CenterEnd)
    val unavailable = stringResource(R.string.player_track_unavailable)
    fun supporting(text: TrackText, available: Boolean): String? =
        listOfNotNull(text.supporting, unavailable.takeIf { !available }).joinToString("·").ifEmpty { null }
    when (panel) {
        SidePanel.Subtitles -> {
            val items = listOf(SubtitleItem(null)) + state.subtitleOptions.map(::SubtitleItem)
            SingleChoicePanel(
                title = stringResource(R.string.player_subtitles),
                options = items,
                selected = items.firstOrNull { it.option?.track?.index == state.selectedSubtitle } ?: items.first(),
                optionKey = { it.option?.track?.index ?: -1 },
                onSelect = { actions.selectSubtitle(it.option?.track?.index) },
                headline = { item -> item.option?.let { subtitleTrackText(it.track).headline } ?: stringResource(R.string.player_subtitles_off) },
                supporting = { item -> item.option?.let { supporting(subtitleTrackText(it.track), it.available) } },
                isEnabled = { it.option?.available != false },
                modifier = end,
            )
        }
        SidePanel.Audio -> state.audioOptions.firstOrNull()?.let { first ->
            SingleChoicePanel(
                title = stringResource(R.string.player_audio),
                options = state.audioOptions,
                selected = state.audioOptions.firstOrNull { it.track.index == state.selectedAudio } ?: first,
                optionKey = { it.track.index },
                onSelect = { actions.selectAudio(it.track.index) },
                headline = { audioTrackText(it.track).headline },
                supporting = { supporting(audioTrackText(it.track), it.available) },
                isEnabled = { it.available },
                modifier = end,
            )
        }
        else -> Unit
    }
}

@Composable
private fun feedbackText(feedback: CastKeyFeedback, state: CastUiState): String = when (feedback) {
    is CastKeyFeedback.Subtitle -> stringResource(
        R.string.player_key_subtitle,
        state.subtitleOptions.firstOrNull { it.track.index == feedback.index }?.let { fullText(subtitleTrackText(it.track)) }
            ?: stringResource(R.string.player_subtitles_off),
    )
    is CastKeyFeedback.Audio -> stringResource(
        R.string.player_key_audio,
        state.audioOptions.firstOrNull { it.track.index == feedback.index }?.let { fullText(audioTrackText(it.track)) }.orEmpty(),
    )
}

@Composable
private fun fullText(text: TrackText): String = joinWithDot(listOfNotNull(text.headline, text.supporting))
