package io.github.gladtbam.koi.feature.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import io.github.gladtbam.koi.core.data.KeyBindings
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.core.designsystem.onPointerActivity
import io.github.gladtbam.koi.core.designsystem.pointerTap
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.LoadingDisplay
import io.github.gladtbam.koi.core.model.PictureBrightness
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.rememberTitleLogo
import io.github.gladtbam.koi.core.ui.spokenAs
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.player.engine.KoiPlayback
import kotlinx.coroutines.delay

/** 按键换字幕、音轨或调字幕时间后，提示显示多久。 */
internal const val KEY_FEEDBACK_MS = 2_500L

@Composable
fun PlayerScreen(viewModel: PlayerViewModel, onExit: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    val remoteMessage by viewModel.remoteMessage.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val simple = LocalInterfaceEffects.current.simple
    val keyBindings = rememberKeyBindings(settings, simple)
    val subtitlePage by viewModel.subtitlePageState.collectAsStateWithLifecycle()
    val screenshots by viewModel.screenshotsState.collectAsStateWithLifecycle()
    val locked by viewModel.childLock.active.collectAsStateWithLifecycle()
    val lockHints by viewModel.childLock.hints.collectAsStateWithLifecycle()
    val groupWaiting by viewModel.groupWaiting.collectAsStateWithLifecycle()
    val reconnecting by viewModel.reconnecting.collectAsStateWithLifecycle()
    // 按键直接换字幕、音轨或调字幕时间后，顶部提示一会儿现在是什么。放在这一层：换音轨要请服务器转码时会换播放器，
    // 下面的界面状态跟着重来，提示不能跟着丢
    var keyFeedback by remember { mutableStateOf<KeyFeedback?>(null) }
    var keyFeedbackSerial by remember { mutableIntStateOf(0) }
    LaunchedEffect(keyFeedback) {
        if (keyFeedback != null) {
            delay(KEY_FEEDBACK_MS)
            keyFeedback = null
        }
    }

    LaunchedEffect(state) {
        if (state == PlayerUiState.Finished) onExit()
    }

    // 播放页不在 Surface 里，文字默认是黑色，在这里统一设成浅色
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Box(modifier = Modifier.fillMaxSize().background(KoiTheme.colors.videoBackground)) {
            val ready = state as? PlayerUiState.Ready
            // 退出时状态先变成“结束”，画面还要留一小会儿：照最后的样子显示，免得比例和字幕样式跳一下
            val lastReady = remember { LastReady() }
            if (ready != null) lastReady.state = ready
            // 控制栏底部（进度条以下）的上边缘，在整个页面里的位置；控制栏收起时为 null。字幕让开这一块
            var controlsTop by remember { mutableStateOf<Float?>(null) }
            val videoViews = remember { VideoViews() }
            playback?.let {
                VideoLayer(
                    playback = it,
                    views = videoViews,
                    subtitleVariant = ready?.subtitleVariant(),
                    look = lastReady.state?.videoLook() ?: VideoLook(),
                    controlsTop = controlsTop,
                )
            }
            when (val current = state) {
                PlayerUiState.Loading -> {
                    BackHandler { if (!viewModel.childLock.onBack()) onExit() }
                    Spinner(Modifier.align(Alignment.Center))
                }
                is PlayerUiState.Failed -> ErrorOverlay(current.error, onRetry = viewModel::retry, onExit = onExit)
                is PlayerUiState.Ready -> playback?.let {
                    // 重试会换一个播放器，界面状态跟着重来
                    key(it) {
                        PlaybackContent(
                            state = current,
                            playback = it,
                            actions = viewModel,
                            keyBindings = keyBindings,
                            settings = settings,
                            keyFeedback = keyFeedback,
                            onKeyFeedback = { make ->
                                keyFeedbackSerial++
                                keyFeedback = make(keyFeedbackSerial)
                            },
                            subtitlePage = subtitlePage,
                            screenshots = screenshots,
                            videoViews = videoViews,
                            onControlsTopChange = { controlsTop = it },
                            onExit = onExit,
                            childLock = viewModel.childLock,
                            locked = locked,
                            groupWaiting = groupWaiting,
                            reconnecting = reconnecting,
                        )
                    }
                }
                PlayerUiState.Finished -> Unit
            }
            // 放在这一层：加载下一集时按键也要有回应。让开画面中间的转圈
            if (locked) {
                ChildLockHint(
                    lockHints,
                    Modifier.align(BiasAlignment(horizontalBias = 0f, verticalBias = 0.45f)),
                )
            }
            remoteMessage?.let { message ->
                RemoteMessageCard(
                    message,
                    Modifier.align(Alignment.TopCenter).padding(top = 48.dp),
                )
            }
            PictureDim(lastReady.state?.pictureBrightnessPercent ?: PictureBrightness.DEFAULT_PERCENT)
        }
    }
}

/** 设置里给播放页的按键定的操作；简洁界面里只用一部分。投屏的播放页也用它。 */
@Composable
internal fun rememberKeyBindings(settings: PlaybackSettings, simple: Boolean): KeyBindings =
    remember(settings.remoteKeyBindings, settings.remoteLongPressBindings, simple) {
        RemoteKeyBindings.resolveAll(settings.remoteKeyBindings, settings.remoteLongPressBindings)
            .let { if (simple) it.simple() else it }
    }

/** 盖在画面上的一切：控制栏、面板、提示，还有按键。 */
@Composable
private fun PlaybackContent(
    state: PlayerUiState.Ready,
    playback: KoiPlayback,
    actions: PlayerActions,
    keyBindings: KeyBindings,
    settings: PlaybackSettings,
    keyFeedback: KeyFeedback?,
    onKeyFeedback: (make: (Int) -> KeyFeedback) -> Unit,
    subtitlePage: LanPageState,
    screenshots: ScreenshotsState,
    videoViews: VideoViews,
    onControlsTopChange: (Float?) -> Unit,
    onExit: () -> Unit,
    childLock: ChildLock,
    locked: Boolean,
    groupWaiting: Boolean,
    reconnecting: Boolean,
) {
    val player = playback.player
    val overlays = remember { PlayerOverlays() }
    val scrubber = remember { Scrubber(player, actions) }
    val rootFocus = remember { FocusRequester() }
    val seekBarFocus = remember { FocusRequester() }
    val jumpFocus = remember { FocusRequester() }
    // 每次按键加一，用来重新计算收起控制栏的时间
    var interactions by remember { mutableIntStateOf(0) }

    val currentState by rememberUpdatedState(state)
    val currentBindings by rememberUpdatedState(keyBindings)
    val currentSimple by rememberUpdatedState(LocalInterfaceEffects.current.simple)
    val currentSeekSeconds by rememberUpdatedState(settings.seekSeconds)
    val currentOnExit by rememberUpdatedState(onExit)
    val currentOnKeyFeedback by rememberUpdatedState(onKeyFeedback)
    val root = LocalView.current
    val capture = remember(root) {
        FrameCapture(
            root = root,
            views = videoViews,
            videoWidth = { player.videoSize.width },
            brightnessPercent = { currentState.subtitleLook.brightness(playback.diagnostics.showsHdr.value) },
        )
    }
    val keys = remember {
        PlayerKeys(
            state = { currentState },
            bindings = { currentBindings },
            simple = { currentSimple },
            seekSeconds = { currentSeekSeconds },
            player = player,
            actions = actions,
            overlays = overlays,
            scrubber = scrubber,
            onExit = { currentOnExit() },
            onScreenshot = { subtitles -> actions.screenshots.take(capture, subtitles) },
            onFeedback = { currentOnKeyFeedback(it) },
            onTimeTyped = { jumpFocus.tryRequestFocus() },
        )
    }

    LaunchedEffect(locked) {
        if (locked) scrubber.cancel()
        overlays.showLock(locked)
    }
    KeepScreenOn(state.isPlaying)
    TrackSkipSegments(state, player, actions, overlays, scrubber)
    HideOverlays(state, overlays, scrubber, settings.controlBarSeconds, interactions, groupWaiting)
    CloseFrameStep(state, actions, overlays)
    val noAudioNotice = showsNoAudioNotice(state)
    ShowKeyHelp(state, actions, overlays, keys)
    LaunchedEffect(overlays.controls, overlays.panel != null, overlays.info, state.error) {
        // 等一帧，让控件先挂上焦点请求器
        withFrameNanos { }
        when {
            state.error != null -> Unit
            // 直接打开到章节那一排时，焦点由控制栏给到当前章节
            overlays.controls -> if (overlays.row == null) seekBarFocus.tryRequestFocus()
            overlays.panel == null && !overlays.info -> rootFocus.tryRequestFocus()
        }
    }
    BackHandler { if (!childLock.onBack()) keys.onBack() }

    val item = state.item
    val spokenTitle = spokenTitle(item)
    // 控制栏每次打开都是新的，放在这里才不用每次等它加载
    val logo = rememberTitleLogo(item.logo, PlayerLogoHeight)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(rootFocus)
            // 控制栏收起时焦点在整个画面上。上面有别的内容时不能有文字，不然读屏会把焦点从面板拉回画面
            .then(if (overlays.takesFocus || state.error != null) Modifier else Modifier.spokenAs(spokenTitle))
            .onPreviewKeyEvent { event ->
                // 按住加速时不停地收到重复，不算在操作，控制栏照常收起
                if (!state.fastWhileHeld) interactions++
                event.toInput()?.let(keys::onPreviewKey) == true
            }
            .onKeyEvent { event -> event.toInput()?.let(keys::onKey) == true }
            .focusable()
            .onPointerActivity { interactions++ }
            .pointerTap(keys::onTap),
    ) {
        if (overlays.pauseInfo) PauseInfoOverlay(state, logo)
        val cornerTaken = overlays.takesFocus || overlays.keyHelp || state.error != null
        PlayingCorner(state.playingClock, settings.loadingDisplay, playback, hidden = cornerTaken)
        if (overlays.keyHelp) KeyHelpOverlay(RemoteKeyBindings.help(keyBindings), settings.seekSeconds)
        if (overlays.controls && overlays.panel == null) {
            PlayerControls(
                state = state,
                logo = logo,
                player = player,
                scrubber = scrubber,
                storedMillis = { playback.storedMillis },
                seekBarFocus = seekBarFocus,
                onScrub = keys::scrub,
                onSeekBarCenter = { if (scrubber.target != null) scrubber.commit() else actions.togglePlay() },
                onTogglePlay = actions::togglePlay,
                onStop = onExit,
                settings = settings,
                onSeekBy = scrubber::seekBy,
                onPreviousEpisode = actions::playPreviousEpisode,
                onNextEpisode = actions::playNextEpisode,
                onOpen = overlays::open,
                onOpenMore = { overlays.openPanel(SidePanel.More) },
                row = overlays.row,
                onRowChange = { overlays.row = it },
                onSelectChapter = {
                    scrubber.seekTo(it.startMillis)
                    overlays.controls = false
                },
                onSelectEpisode = {
                    actions.playSeasonEpisode(it)
                    overlays.controls = false
                },
                loadThumbnail = actions::thumbnail,
                onBottomBarTop = onControlsTopChange,
                belowClock = { if (settings.loadingDisplay != LoadingDisplay.OFF) LoadingLine(playback) },
            )
            DisposableEffect(Unit) { onDispose { onControlsTopChange(null) } }
        }
        if (showsBuffering(state.isBuffering, overlays.frameStep) && state.error == null) {
            BufferingHint(playback, reconnecting, Modifier.align(Alignment.Center), state.stall, state.canLowerQuality)
        }
        PlayerPanels(
            state = state,
            player = player,
            diagnostics = playback.diagnostics,
            blackBars = videoViews.blackBars,
            actions = actions,
            overlays = overlays,
            scrubber = scrubber,
            subtitlePage = subtitlePage,
            screenshots = screenshots,
            onScreenshot = { actions.screenshots.take(capture) },
            jumpFocus = jumpFocus,
            settings = settings,
        )
        val notice = state.notice
        if (!overlays.info &&
            (
                overlays.exitArmed || overlays.frameStep || groupWaiting || noAudioNotice || notice != null ||
                    keyFeedback != null || state.playingFast
                )
        ) {
            Hints(overlays) {
                if (overlays.frameStep) {
                    val shown by playback.frames.shownMillis.collectAsStateWithLifecycle(initialValue = null)
                    FrameStepHint(shown)
                }
                if (overlays.exitArmed) PlayerHint(stringResource(R.string.player_exit_hint))
                if (groupWaiting) PlayerHint(stringResource(R.string.player_group_waiting))
                if (noAudioNotice) PlayerHint(stringResource(R.string.player_no_audio))
                if (notice != null) PlayerHint(noticeText(notice, state))
                if (state.playingFast) PlayerHint(stringResource(R.string.player_fast_while_held))
                if (keyFeedback != null) {
                    PlayerHint(keyFeedbackText(keyFeedback, state, state.subtitleTiming.delayMillis))
                }
            }
        }
        // 睡眠定时快到了：面板、控制栏开着时也提示，放在画面中间。锁着时按键取消不了定时，不提示，到时间照样停
        state.sleepPromptSeconds?.let { seconds ->
            if (state.error == null && !overlays.locked) {
                SleepPrompt(seconds, Modifier.align(Alignment.Center))
            }
        }
        SkipPrompts(state, overlays, onTap = keys::onPromptTap)
        state.error?.let { ErrorOverlay(it, onRetry = actions::retry, onExit = onExit) }
    }
}

internal fun KeyEvent.toInput(): KeyInput? {
    if (type != KeyEventType.KeyDown && type != KeyEventType.KeyUp) return null
    val event = nativeKeyEvent
    return KeyInput(event.keyCode, down = type == KeyEventType.KeyDown, event.repeatCount, event.isCanceled)
}

/** 播放页最后一次能播时的状态。只在重组时读写，不用通知界面。 */
private class LastReady {
    var state: PlayerUiState.Ready? = null
}
