package io.github.gladtbam.koi.feature.player

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Typeface
import android.view.KeyEvent as AndroidKeyEvent
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.state.rememberPresentationState
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.KeyBindings
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitle
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.fonts.BundledFonts
import io.github.gladtbam.koi.core.fonts.CjkVariant
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.RemoteKeyHelp
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.ui.MediaNumbers
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.RemoteKeyHelpCard
import io.github.gladtbam.koi.core.ui.SidePanelWidth
import io.github.gladtbam.koi.core.ui.StatusAction
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.TrackText
import io.github.gladtbam.koi.core.ui.applyTextSubtitleStyle
import io.github.gladtbam.koi.core.ui.audioTrackText
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.isScreenReaderOn
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.loadErrorMessage
import io.github.gladtbam.koi.core.ui.remoteKeyHelpSpeech
import io.github.gladtbam.koi.core.ui.spokenAs
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.streamQualityText
import io.github.gladtbam.koi.core.ui.subtitleTrackText
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.player.engine.AudioDecoding
import io.github.gladtbam.koi.player.engine.KoiPlayback
import io.github.gladtbam.koi.player.engine.PlaybackDiagnostics
import io.github.gladtbam.koi.player.engine.SubtitleLayouts
import io.github.gladtbam.koi.player.engine.SubtitlePlacement
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** 播放中一段时间没操作就收起控制栏。 */
private const val CONTROLS_TIMEOUT_MS = 5_000L

/** 读屏开着时的，等它念完。 */
private const val SPOKEN_CONTROLS_TIMEOUT_MS = 20_000L

/** 快进快退停下来这么久之后才真正跳转，连按几下只跳一次。 */
private const val SCRUB_COMMIT_DELAY_MS = 700L

/** 第一次按返回键后，这段时间内再按一次才退出。 */
private const val EXIT_CONFIRM_WINDOW_MS = 2_500L

/** 没有能播放的音轨时，开始播放后提示这么久。 */
private const val NO_AUDIO_NOTICE_MS = 8_000L

/** 多久看一次播到了哪个可跳过的片段。 */
private const val SEGMENT_POLL_MS = 250L

/** 按键换字幕、音轨或调字幕时间后，提示显示多久。 */
private const val KEY_FEEDBACK_MS = 2_500L

/** 进入片段后跳过提示显示多久。 */
private const val SKIP_PROMPT_MS = 8_000L

/** 音量键这类归系统管的键；返回键虽然也归系统，这里要自己处理。 */
private fun isSystemKey(event: KeyEvent): Boolean = event.key != Key.Back && RemoteKeyBindings.isReserved(event.nativeKeyEvent.keyCode)

/** 第一次播放时盖在画面上的按键说明。 */
@Composable
private fun KeyHelpOverlay(rows: List<RemoteKeyHelp>, seekSeconds: SeekSeconds) {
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

/** 显示着片名和简介时，绑定了这些操作的键收起后接着播放。 */
private val RESUME_ACTIONS = setOf(RemoteAction.PLAY_PAUSE, RemoteAction.PLAY)

@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    onExit: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    val remoteMessage by viewModel.remoteMessage.collectAsStateWithLifecycle()
    val keyBindings by viewModel.keyBindings.collectAsStateWithLifecycle()
    val seekSeconds by viewModel.seekSeconds.collectAsStateWithLifecycle()
    val subtitlePage by viewModel.subtitlePageState.collectAsStateWithLifecycle()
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
    val player = playback?.player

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
            playback?.let {
                VideoLayer(
                    playback = it,
                    subtitleVariant = ready?.subtitleVariant(),
                    textStyle = lastReady.state?.textSubtitleStyle ?: TextSubtitleStyle(),
                    brightnessPercent = lastReady.state?.subtitleLook?.brightnessPercent ?: SubtitleLook.DEFAULT_PERCENT,
                    pictureSize = lastReady.state?.pictureSize ?: PictureSize.ORIGINAL,
                    subtitlesInBlackBar = lastReady.state?.subtitlesInBlackBar == true,
                    controlsTop = controlsTop,
                )
            }
            when (val current = state) {
                PlayerUiState.Loading -> {
                    BackHandler(onBack = onExit)
                    Spinner(Modifier.align(Alignment.Center))
                }
                is PlayerUiState.Failed -> ErrorOverlay(current.error, onRetry = viewModel::retry, onExit = onExit)
                is PlayerUiState.Ready -> playback?.let {
                    // 重试会换一个播放器，界面状态跟着重来
                    key(it) {
                        PlaybackContent(
                            state = current,
                            player = it.player,
                            keyBindings = keyBindings,
                            seekSeconds = seekSeconds,
                            keyFeedback = keyFeedback,
                            onKeyFeedback = { make ->
                                keyFeedbackSerial++
                                keyFeedback = make(keyFeedbackSerial)
                            },
                            diagnostics = it.diagnostics,
                            onSelectAudio = viewModel::selectAudio,
                            onSelectSubtitle = viewModel::selectSubtitle,
                            onSelectSecondarySubtitle = viewModel::selectSecondarySubtitle,
                            onSubtitleDelayChange = viewModel::updateSubtitleDelay,
                            onSubtitleLookChange = viewModel::updateSubtitleLook,
                            onSearchSubtitles = viewModel::searchRemoteSubtitles,
                            onDownloadSubtitle = viewModel::downloadRemoteSubtitle,
                            subtitlePage = subtitlePage,
                            onOpenSubtitlePage = viewModel::openSubtitlePage,
                            onCloseSubtitlePage = viewModel::closeSubtitlePage,
                            onDeleteLocalSubtitle = viewModel::deleteLocalSubtitle,
                            onSelectQuality = viewModel::selectQuality,
                            onSelectSpeed = viewModel::setPlaybackSpeed,
                            onSelectPictureSize = viewModel::setPictureSize,
                            onSelectVideoDecoding = viewModel::selectVideoDecoding,
                            onSelectSleepTimer = viewModel::setSleepTimer,
                            onDismissSleepPrompt = viewModel::dismissSleepPrompt,
                            onNightModeChange = viewModel::setNightMode,
                            onDialogueBoostChange = viewModel::setDialogueBoost,
                            onStepVolumeBoost = viewModel::stepVolumeBoost,
                            onResetVolumeBoost = { viewModel.setVolumeBoost(0) },
                            onAudioDelayChange = viewModel::updateAudioDelay,
                            onRetry = viewModel::retry,
                            onNextEpisode = viewModel::playNextEpisode,
                            onPreviousEpisode = viewModel::playPreviousEpisode,
                            onUploadDiagnostics = viewModel::uploadDiagnostics,
                            onSeekToSubtitleLine = viewModel::seekToSubtitleLine,
                            onSkip = viewModel::skip,
                            onAutoSkip = viewModel::autoSkip,
                            onUndoAutoSkip = viewModel::undoAutoSkip,
                            onPlayEpisode = viewModel::playSeasonEpisode,
                            loadThumbnail = viewModel::thumbnail,
                            onControlsTopChange = { controlsTop = it },
                            onExit = onExit,
                            transport = viewModel.transport,
                            onOpenKeyHelp = viewModel::openKeyHelp,
                            onCloseKeyHelp = viewModel::closeKeyHelp,
                            groupWaiting = groupWaiting,
                            reconnecting = reconnecting,
                        )
                    }
                }
                PlayerUiState.Finished -> Unit
            }
            remoteMessage?.let { message ->
                RemoteMessageCard(
                    message,
                    Modifier.align(Alignment.TopCenter).padding(top = 48.dp),
                )
            }
        }
    }
}

/** 手机发来的消息，盖在所有内容上面。 */
@Composable
private fun RemoteMessageCard(message: RemoteMessage, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .widthIn(max = 640.dp)
            .background(KoiTheme.colors.playerPanel, RoundedCornerShape(8.dp))
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        message.header?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
        Text(message.text, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * 视频和字幕，大小按 [pictureSize] 算，见 [PictureLayout]。libass 字幕层和画面看得见的部分一样大，
 * 字幕的位置才和画面对得上；Media3 画的字幕一直按原比例的画面放，只有 16:9 高清画布的图形字幕铺在整个屏幕上，
 * 见 [BitmapSubtitleLayout]。
 *
 * [subtitlesInBlackBar] 为 true、画面上下有黑边时，两种字幕的层都往下伸到屏幕底边，没有定位的对白落到黑边里，
 * 带定位的还在画面上原来的地方。
 *
 * 有第二条字幕时，两条按设置摆开，见 [SubtitlePlacement]：这里挪 Media3 画的，libass 画的在字幕层里挪。
 * 控制栏打开时（[controlsTop] 不为 null），下半的字幕移到控制栏上方，同样两边各挪各的。
 * 文字字幕按 [textStyle] 画，估算它们的范围时也按这个字号和底边距。Media3 画的字幕调暗到 [brightnessPercent]，
 * libass 画的在字幕层里调。
 */
@OptIn(UnstableApi::class)
@Composable
private fun BoxScope.VideoLayer(
    playback: KoiPlayback,
    subtitleVariant: CjkVariant?,
    textStyle: TextSubtitleStyle,
    brightnessPercent: Int,
    pictureSize: PictureSize,
    subtitlesInBlackBar: Boolean,
    controlsTop: Float?,
) {
    val player = playback.player
    val presentationState = rememberPresentationState(player)
    val cues by rememberCues(player)
    val secondaryCues by playback.secondarySubtitleCues.collectAsState()
    val libassLayouts = playback.libassSubtitleLayouts.collectAsState()
    // 没有 Media3 画的字幕时，libass 字幕挪来挪去和这里无关，不用跟着重组
    val libass by remember {
        derivedStateOf { if (cues.isEmpty() && secondaryCues.isEmpty()) SubtitleLayouts.EMPTY else libassLayouts.value }
    }
    var screenSize by remember { mutableStateOf(IntSize.Zero) }
    val context = LocalContext.current
    // 和界面、ASS 缺字体时用的是同一个内置字体
    val typeface = remember(subtitleVariant) {
        BundledFonts.notoSansCjk(context, subtitleVariant ?: BundledFonts.defaultVariant())
    }
    val aspect = presentationState.videoSizeDp?.let { if (it.height > 0) it.width / it.height else null }
    fun layoutOn(screen: IntSize) = PictureLayout.of(screen, aspect, pictureSize, subtitlesInBlackBar)
    val picture = remember(screenSize, aspect, pictureSize, subtitlesInBlackBar) { layoutOn(screenSize) }
    val metrics = remember(textStyle, typeface, picture.cueScale) {
        TextCueMetrics.of(textStyle).withFont(typeface).onTallerLayer(picture.cueScale)
    }
    val libassTop = centeredTop(screenSize.height, picture.visible.height).toFloat()
    val bottomLimit = subtitleBottomLimit(controlsTop, screenSize.height, picture.libassLayer.height, libassTop)
    val placed = remember(cues, secondaryCues, libass, screenSize, picture, metrics, bottomLimit) {
        placeCues(cues, secondaryCues, libass, playback.secondarySubtitlePosition, screenSize, picture, metrics, bottomLimit)
    }
    SideEffect {
        playback.setCueSubtitleLayouts(placed.layouts)
        playback.subtitleBottomLimit = bottomLimit
        playback.pictureCrop = picture.crop
    }
    Box(modifier = Modifier.centered { layoutOn(it).picture }) {
        // SurfaceView 让视频直接交给硬件合成，不经过界面绘制，低端设备上最省
        PlayerSurface(player = player, modifier = Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_SURFACE_VIEW)
        if (presentationState.coverSurface) {
            Box(Modifier.fillMaxSize().background(KoiTheme.colors.videoBackground))
        }
    }
    // libass 的字幕层是窗口下面的独立 Surface，叠放顺序和 View 的先后无关。但它在窗口上挖洞，
    // 会清掉画在它之前的内容，所以 Media3 自己画的 SRT、PGS 字幕都放在它后面
    AssSubtitles(playback, Modifier.centered(alignTo = { layoutOn(it).visible }) { layoutOn(it).libassLayer })
    CueSubtitles(
        cues = placed.video,
        typeface = typeface,
        textStyle = textStyle,
        brightnessPercent = brightnessPercent,
        metrics = metrics,
        modifier = Modifier.centered(alignTo = { layoutOn(it).fit }) { layoutOn(it).cueLayer },
    )
    FullFrameBitmapSubtitles(placed.fullFrame, brightnessPercent, Modifier.fillMaxSize().onSizeChanged { screenSize = it })
}

/**
 * 换成 [typeface] 量出来的行高和上下留白。Media3 用 StaticLayout 排字幕，中间的行高是 descent - ascent，
 * 打开了 includePad，第一行上面留到 top、最后一行下面留到 bottom。
 */
private fun TextCueMetrics.withFont(typeface: Typeface): TextCueMetrics {
    val size = 100f
    val font = Paint().apply {
        this.typeface = typeface
        textSize = size
    }.fontMetrics
    return withFont(
        lineHeight = (font.descent - font.ascent) / size,
        padding = ((font.ascent - font.top) + (font.bottom - font.descent)) / size,
    )
}

/** 摆好的 Media3 字幕：画在原比例画面上的、画在整个屏幕上的，以及它们没挪之前在 libass 字幕层上的范围。 */
private class PlacedCues(val video: List<Cue>, val fullFrame: List<Cue>, val layouts: SubtitleLayouts)

/**
 * 第一条字幕 [primary]、第二条 [secondary]（都是 Media3 画的），和 libass 画的 [libass] 一起按 [position] 摆。
 * 16:9 画布的图形字幕先换算到屏幕上（[screen]），再都换算到 libass 字幕层上来比，各层的位置见 [picture]。
 * 文字字幕的范围按 [metrics] 估算。
 */
@OptIn(UnstableApi::class)
private fun placeCues(
    primary: List<Cue>,
    secondary: List<Cue>,
    libass: SubtitleLayouts,
    position: SecondarySubtitlePosition,
    screen: IntSize,
    picture: PictureLayout,
    metrics: TextCueMetrics,
    bottomLimit: Float,
): PlacedCues {
    val libassTop = centeredTop(screen.height, picture.visible.height).toFloat()
    val libassHeight = picture.libassLayer.height.toFloat()
    val fitTop = centeredTop(screen.height, picture.fit.height).toFloat()
    val fitLayer = CueLayer.of(libassTop, libassHeight, fitTop, picture.cueLayer.height.toFloat())
    val screenLayer = CueLayer.of(libassTop, libassHeight, 0f, screen.height.toFloat())
    fun split(cues: List<Cue>): Pair<List<Cue>, List<Cue>> {
        val (fullFrame, inVideo) = cues.partition { it.isOnFullFrameCanvas() }
        val fitted = if (screen == IntSize.Zero) emptyList() else fullFrame.map { it.fittedToFullFrame(screen.width, screen.height) }
        return inVideo.map { CuePlacement.onTallerLayer(it, picture.cueScale) } to fitted
    }
    val (primaryVideo, primaryScreen) = split(primary)
    val (secondaryVideo, secondaryScreen) = split(secondary)
    val layouts = SubtitleLayouts(
        primary = cueLayout(listOf(primaryVideo to fitLayer, primaryScreen to screenLayer), metrics),
        secondary = cueLayout(listOf(secondaryVideo to fitLayer, secondaryScreen to screenLayer), metrics),
    )
    val shifts = SubtitlePlacement.shifts(
        layouts.primary.union(libass.primary),
        layouts.secondary.union(libass.secondary),
        position,
        bottomLimit,
    )
    return PlacedCues(
        video = primaryVideo.shifted(fitLayer, shifts.primaryTop, shifts.primaryBottom, metrics) +
            secondaryVideo.shifted(fitLayer, shifts.secondaryTop, shifts.secondaryBottom, metrics),
        fullFrame = primaryScreen.shifted(screenLayer, shifts.primaryTop, shifts.primaryBottom, metrics) +
            secondaryScreen.shifted(screenLayer, shifts.secondaryTop, shifts.secondaryBottom, metrics),
        layouts = layouts,
    )
}

@Composable
private fun rememberCues(player: Player): State<List<Cue>> {
    val cues = remember(player) { mutableStateOf<List<Cue>>(player.currentCues.cues) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onCues(cueGroup: CueGroup) {
                cues.value = cueGroup.cues
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    return cues
}

/** 16:9 高清画布的图形字幕，已经按比例换算到整个屏幕上，见 [BitmapSubtitleLayout]。 */
@OptIn(UnstableApi::class)
@Composable
private fun FullFrameBitmapSubtitles(cues: List<Cue>, brightnessPercent: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val subtitleView = remember { SubtitleView(context) }
    LaunchedEffect(subtitleView, brightnessPercent) { subtitleView.dimTo(brightnessPercent) }
    AndroidView(
        factory = { subtitleView },
        update = { it.setCues(cues) },
        modifier = modifier,
    )
}

/** 整个 View 的颜色按比例调暗，透明度不变，文字和图片字幕都适用。原亮度时不多占一块离屏缓冲。 */
private fun View.dimTo(brightnessPercent: Int) {
    if (brightnessPercent >= SubtitleLook.DEFAULT_PERCENT) {
        setLayerType(View.LAYER_TYPE_NONE, null)
        return
    }
    val scale = brightnessPercent / 100f
    val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(scale, scale, scale, 1f) }) }
    setLayerType(View.LAYER_TYPE_HARDWARE, paint)
}

/** libass 字幕层。选中的字幕不是 ASS 时没有内容。 */
@Composable
private fun AssSubtitles(playback: KoiPlayback, modifier: Modifier = Modifier) {
    // 换了一次播放就重新建 View，叠加层绑定的是创建时的那次播放
    key(playback) {
        AndroidView(factory = playback::createAssSubtitleView, modifier = modifier)
    }
}

/**
 * Media3 自己渲染的 SRT、WebVTT 和图形字幕，选中 ASS 时没有内容。
 *
 * 文字字幕按设置里的 [textStyle] 画，用按字幕语言选好简繁日字形的 [typeface]，换字幕时跟着换。
 * 字号和底边距用 [metrics] 里的：字幕层伸进黑边时和设置里的不同。
 */
@OptIn(UnstableApi::class)
@Composable
private fun CueSubtitles(
    cues: List<Cue>,
    typeface: Typeface,
    textStyle: TextSubtitleStyle,
    brightnessPercent: Int,
    metrics: TextCueMetrics,
    modifier: Modifier = Modifier,
) {
    val colors = KoiTheme.colors
    val context = LocalContext.current
    val subtitleView = remember {
        SubtitleView(context).apply {
            setApplyEmbeddedStyles(true)
            setApplyEmbeddedFontSizes(true)
        }
    }
    LaunchedEffect(subtitleView, textStyle, typeface, colors, metrics) {
        subtitleView.applyTextSubtitleStyle(textStyle, colors, typeface)
        subtitleView.setFractionalTextSize(metrics.textSize)
        subtitleView.setBottomPaddingFraction(metrics.bottomPadding)
    }
    LaunchedEffect(subtitleView, brightnessPercent) { subtitleView.dimTo(brightnessPercent) }
    AndroidView(
        factory = { subtitleView },
        update = { it.setCues(cues) },
        modifier = modifier,
    )
}

@Composable
private fun BoxScope.PlaybackContent(
    state: PlayerUiState.Ready,
    player: Player,
    keyBindings: KeyBindings,
    seekSeconds: SeekSeconds,
    keyFeedback: KeyFeedback?,
    onKeyFeedback: ((Int) -> KeyFeedback) -> Unit,
    diagnostics: PlaybackDiagnostics,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int?) -> Unit,
    onSelectSecondarySubtitle: (Int?) -> Unit,
    onSubtitleDelayChange: ((Long) -> Long) -> Unit,
    onSubtitleLookChange: ((SubtitleLook) -> SubtitleLook) -> Unit,
    onSearchSubtitles: (String) -> Unit,
    onDownloadSubtitle: (RemoteSubtitle) -> Unit,
    subtitlePage: LanPageState,
    onOpenSubtitlePage: () -> Unit,
    onCloseSubtitlePage: () -> Unit,
    onDeleteLocalSubtitle: (LocalSubtitle) -> Unit,
    onSelectQuality: (StreamQuality) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectPictureSize: (PictureSize) -> Unit,
    onSelectVideoDecoding: (VideoDecoding) -> Unit,
    onSelectSleepTimer: (SleepTimerOption) -> Unit,
    onDismissSleepPrompt: () -> Unit,
    onNightModeChange: (Boolean) -> Unit,
    onDialogueBoostChange: (DialogueBoost) -> Unit,
    onStepVolumeBoost: (Int) -> Unit,
    onResetVolumeBoost: () -> Unit,
    onAudioDelayChange: ((Long) -> Long) -> Unit,
    onRetry: () -> Unit,
    onNextEpisode: () -> Unit,
    onPreviousEpisode: () -> Unit,
    onUploadDiagnostics: (String) -> Unit,
    onSeekToSubtitleLine: (next: Boolean) -> Unit,
    onSkip: (MediaSegment) -> Unit,
    onAutoSkip: (MediaSegment) -> Boolean,
    onUndoAutoSkip: () -> Unit,
    onPlayEpisode: (MediaItem) -> Unit,
    loadThumbnail: suspend (Int) -> ImageBitmap?,
    onControlsTopChange: (Float?) -> Unit,
    onExit: () -> Unit,
    transport: PlayerTransport,
    onOpenKeyHelp: () -> Boolean,
    onCloseKeyHelp: () -> Unit,
    groupWaiting: Boolean,
    reconnecting: Boolean,
) {
    var controlsVisible by remember { mutableStateOf(false) }
    // 正在播的可跳过片段；进入片段时右下角提示一会儿
    var activeSegment by remember { mutableStateOf<MediaSegment?>(null) }
    var promptSegment by remember { mutableStateOf<MediaSegment?>(null) }
    // 右侧面板：字幕、音轨、画质；同时只开一个
    var panel by remember { mutableStateOf<SidePanel?>(null) }
    // 控制栏下方焦点所在的那一排（章节、本季剧集）；焦点在进度条或按钮上时为 null
    var osdRow by remember { mutableStateOf<OsdRow?>(null) }
    val panelVisible = panel != null
    // 跳到指定时间面板里已经输入的数字，见 TimeEntry
    var typedTime by remember { mutableStateOf("") }
    val jumpFocus = remember { FocusRequester() }
    val locale = LocalConfiguration.current.locales[0]
    // 服务器说这个账号不能转码时没有画质可选了，开着的画质面板也收起
    val canPickQuality = state.qualityOptions.size > 1
    LaunchedEffect(canPickQuality) {
        if (!canPickQuality && panel == SidePanel.Quality) panel = null
    }
    var infoVisible by remember { mutableStateOf(false) }
    var scrubTarget by remember { mutableStateOf<Long?>(null) }
    var exitArmed by remember { mutableStateOf(false) }
    // 取消睡眠定时的那个键，松开之前都不再处理
    var swallowKey by remember { mutableStateOf<Int?>(null) }
    var noAudioNotice by remember { mutableStateOf(false) }
    // 每次按键加一，用来重新计算收起控制栏的时间
    var interactions by remember { mutableIntStateOf(0) }
    // 暂停一会儿没按键时，压暗画面显示片名和简介
    var pauseInfoVisible by remember { mutableStateOf(false) }
    // 第一次播放时的按键说明
    var keyHelpVisible by remember { mutableStateOf(false) }
    val rootFocus = remember { FocusRequester() }
    val seekBarFocus = remember { FocusRequester() }
    val keyPress = remember { KeyPressTracker() }

    KeepScreenOn(state.isPlaying)

    fun scrub(forward: Boolean, repeatCount: Int) {
        val step = SeekSteps.stepMillis(repeatCount, seekSeconds.stepMillis) ?: return
        val duration = player.duration.takeIf { it != C.TIME_UNSET }
        scrubTarget = SeekSteps.target(scrubTarget ?: player.currentPosition, step, forward, duration)
        controlsVisible = true
    }

    fun commitScrub() {
        scrubTarget?.let(transport::seekTo)
        scrubTarget = null
    }

    /** 控制栏上的后退和前进。 */
    fun seekBy(forward: Boolean, stepMillis: Long) {
        val duration = player.duration.takeIf { it != C.TIME_UNSET }
        scrubTarget = null
        transport.seekTo(SeekSteps.target(player.currentPosition, stepMillis, forward, duration))
    }

    fun skip(segment: MediaSegment) {
        onSkip(segment)
        promptSegment = null
        activeSegment = null
    }

    fun seekToChapter(next: Boolean) {
        val position = player.currentPosition
        val chapter = if (next) Chapters.next(state.chapters, position) else Chapters.previous(state.chapters, position)
        chapter?.let {
            // 还没跳过去的拖动作废，不然过一会儿又跳回拖动的位置
            scrubTarget = null
            transport.seekTo(it.startMillis)
        }
    }

    /**
     * 上下键（Kodi 的 ChapterOrBigStep）：有两个以上章节、前后还有章节时跳到上一章、下一章，
     * 否则后退、前进一大步。都打开控制栏，看得到跳到了哪里。
     */
    fun chapterOrBigStep(forward: Boolean) {
        val position = player.currentPosition
        val chapter = state.chapters.takeIf { it.size > 1 }?.let {
            if (forward) Chapters.next(it, position) else Chapters.previous(it, position)
        }
        if (chapter != null) {
            scrubTarget = null
            transport.seekTo(chapter.startMillis)
        } else {
            seekBy(forward, SeekSteps.bigStepMillis(player.duration.takeIf { it != C.TIME_UNSET }))
        }
        controlsVisible = true
    }

    fun togglePlay() = transport.togglePlay()

    fun openPanel(target: SidePanel) {
        controlsVisible = false
        infoVisible = false
        panel = target
    }

    /** 打开输入时间的面板，[firstDigit] 是用数字键打开时按下的那个数字。 */
    fun openJumpToTime(firstDigit: Int? = null) {
        typedTime = firstDigit?.let { TimeEntry.add("", it) }.orEmpty()
        openPanel(SidePanel.JumpToTime)
    }

    fun showFeedback(make: (Int) -> KeyFeedback) = onKeyFeedback(make)

    /** 现在做不了的操作（比如没有章节时跳章节）不处理，按键交给系统。 */
    fun canPerform(action: RemoteAction): Boolean = when (action) {
        RemoteAction.PREVIOUS_CHAPTER, RemoteAction.NEXT_CHAPTER, RemoteAction.CHAPTER_PANEL -> state.chapters.isNotEmpty()
        RemoteAction.QUALITY_PANEL -> canPickQuality
        RemoteAction.NEXT_SUBTITLE -> state.subtitleOptions.any { it.available }
        RemoteAction.NEXT_AUDIO -> TrackCycling.nextAudio(state.audioOptions, state.selectedAudio) != null
        RemoteAction.SUBTITLE_EARLIER, RemoteAction.SUBTITLE_LATER,
        RemoteAction.PREVIOUS_SUBTITLE_LINE, RemoteAction.NEXT_SUBTITLE_LINE,
        -> state.selectedSubtitle != null
        RemoteAction.NONE -> false
        else -> true
    }

    /**
     * 执行按键 [keyCode] 绑定的 [action]（见设置里的遥控器按键）。[repeatCount] 是按住时的第几次重复：
     * 快退快进和调字幕时间按住会连续执行，其他的按住只算一次。现在做不了时返回 false，按键交给系统。
     */
    fun perform(action: RemoteAction, keyCode: Int, repeatCount: Int): Boolean {
        if (!canPerform(action)) return false
        val first = repeatCount == 0
        when (action) {
            RemoteAction.PLAY_PAUSE -> if (first) {
                togglePlay()
                controlsVisible = true
            }
            RemoteAction.PLAY -> if (first) {
                transport.play()
                controlsVisible = true
            }
            RemoteAction.PAUSE -> if (first) {
                transport.pause()
                controlsVisible = true
            }
            RemoteAction.SCRUB_BACK -> scrub(forward = false, repeatCount)
            RemoteAction.SCRUB_FORWARD -> scrub(forward = true, repeatCount)
            RemoteAction.SEEK_BACK -> if (first) {
                seekBy(forward = false, seekSeconds.backMillis)
                controlsVisible = true
            }
            RemoteAction.SEEK_FORWARD -> if (first) {
                seekBy(forward = true, seekSeconds.forwardMillis)
                controlsVisible = true
            }
            RemoteAction.PREVIOUS_CHAPTER -> if (first) seekToChapter(next = false)
            RemoteAction.NEXT_CHAPTER -> if (first) seekToChapter(next = true)
            RemoteAction.CHAPTER_OR_BIG_STEP_BACK -> if (first) chapterOrBigStep(forward = false)
            RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD -> if (first) chapterOrBigStep(forward = true)
            RemoteAction.JUMP_BY_DIGIT -> if (first) {
                val digit = RemoteKeyBindings.digit(keyCode)
                digit?.let { RemoteKeys.seekTarget(player.duration, it) }?.let { target ->
                    scrubTarget = null
                    transport.seekTo(target)
                    controlsVisible = true
                }
            }
            RemoteAction.JUMP_TO_TIME -> if (first) openJumpToTime(RemoteKeyBindings.digit(keyCode))
            RemoteAction.PREVIOUS_EPISODE -> if (first) onPreviousEpisode()
            RemoteAction.NEXT_EPISODE -> if (first) onNextEpisode()
            RemoteAction.SHOW_CONTROLS -> if (first) {
                panel = null
                infoVisible = false
                controlsVisible = true
            }
            RemoteAction.SUBTITLE_PANEL -> if (first) openPanel(SidePanel.Subtitles)
            RemoteAction.AUDIO_PANEL -> if (first) openPanel(SidePanel.Audio)
            RemoteAction.QUALITY_PANEL -> if (first) openPanel(SidePanel.Quality)
            RemoteAction.SPEED_PANEL -> if (first) openPanel(SidePanel.Speed)
            RemoteAction.PICTURE_SIZE_PANEL -> if (first) openPanel(SidePanel.Picture)
            RemoteAction.SLEEP_TIMER_PANEL -> if (first) openPanel(SidePanel.SleepTimer)
            RemoteAction.TOGGLE_NIGHT_MODE -> if (first) {
                val enabled = !state.nightMode
                onNightModeChange(enabled)
                showFeedback { KeyFeedback.NightMode(enabled, it) }
            }
            RemoteAction.CHAPTER_PANEL -> if (first) {
                panel = null
                infoVisible = false
                controlsVisible = true
                osdRow = OsdRow.CHAPTERS
            }
            RemoteAction.PLAYBACK_INFO -> if (first) {
                infoVisible = !infoVisible
                if (infoVisible) {
                    controlsVisible = false
                    panel = null
                }
            }
            RemoteAction.NEXT_SUBTITLE -> if (first) {
                val next = TrackCycling.nextSubtitle(state.subtitleOptions, state.selectedSubtitle)
                onSelectSubtitle(next)
                showFeedback { KeyFeedback.Subtitle(next, it) }
            }
            RemoteAction.NEXT_AUDIO -> if (first) {
                TrackCycling.nextAudio(state.audioOptions, state.selectedAudio)?.let { next ->
                    onSelectAudio(next)
                    showFeedback { KeyFeedback.Audio(next, it) }
                }
            }
            RemoteAction.PREVIOUS_SUBTITLE_LINE, RemoteAction.NEXT_SUBTITLE_LINE -> if (first) {
                // 不打开控制栏，免得挡住要看的字幕
                scrubTarget = null
                onSeekToSubtitleLine(action == RemoteAction.NEXT_SUBTITLE_LINE)
            }
            RemoteAction.SUBTITLE_EARLIER, RemoteAction.SUBTITLE_LATER -> {
                val direction = if (action == RemoteAction.SUBTITLE_LATER) 1 else -1
                onSubtitleDelayChange { it + direction * subtitleDelayStep(repeatCount) }
                showFeedback { KeyFeedback.SubtitleDelay(it) }
            }
            RemoteAction.EXIT -> if (first) onExit()
            RemoteAction.NONE -> Unit
        }
        return true
    }

    /**
     * 按设置里的对应处理 [keyCode] 的一个事件，按一下和长按的区分见 [KeyPressTracker]。
     * 返回 false 表示这个键没有对应或者现在做不了，交给系统。
     */
    fun dispatch(keyCode: Int, event: KeyEvent): Boolean {
        val press = keyBindings.press[keyCode]
        val longPress = keyBindings.longPress[keyCode]
        if (press == null && longPress == null) return false
        return when (event.type) {
            KeyEventType.KeyDown -> {
                val repeatCount = event.nativeKeyEvent.repeatCount
                when (keyPress.onDown(keyCode, repeatCount, hasLongPress = longPress != null)) {
                    KeyPressTracker.Outcome.PRESS_NOW -> press != null && perform(press, keyCode, repeatCount)
                    KeyPressTracker.Outcome.LONG_PRESS -> {
                        // 打开了面板时，松开的那一下不能算按了面板里的按钮
                        swallowKey = event.nativeKeyEvent.keyCode
                        keyPress.cancel()
                        longPress?.let { perform(it, keyCode, repeatCount = 0) }
                        true
                    }
                    else -> true
                }
            }
            KeyEventType.KeyUp -> when (keyPress.onUp(keyCode)) {
                KeyPressTracker.Outcome.PRESS -> {
                    press?.let { perform(it, keyCode, repeatCount = 0) }
                    true
                }
                KeyPressTracker.Outcome.IGNORE -> press != null && canPerform(press)
                else -> true
            }
            else -> false
        }
    }

    /** 跳到指定时间的面板打开时，数字键和退格键用来输入，不按绑定执行。不是这些键时返回 false。 */
    fun onTimeKey(event: KeyEvent): Boolean {
        val keyCode = event.nativeKeyEvent.keyCode
        val digit = RemoteKeyBindings.digit(keyCode)
        if (panel != SidePanel.JumpToTime || (digit == null && keyCode != AndroidKeyEvent.KEYCODE_DEL)) return false
        if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
            typedTime = if (digit == null) TimeEntry.delete(typedTime) else TimeEntry.add(typedTime, digit)
            jumpFocus.tryRequestFocus()
        }
        return true
    }

    /** 方向键和确认键以外的键：控制栏、面板打开时也按绑定执行。方向键和确认键在下面 onKeyEvent 里处理。 */
    fun onBoundKey(event: KeyEvent): Boolean {
        val keyCode = RemoteKeyBindings.canonical(event.nativeKeyEvent.keyCode)
        if (RemoteKeyBindings.isNavigation(keyCode)) return false
        // 没用上的媒体键不交给系统：系统会转给正在播放的 Koi，设成“无”的键又变成播放/暂停、换集
        return dispatch(keyCode, event) || RemoteKeyBindings.isMediaKey(keyCode)
    }

    // 片段不多，每隔一会儿看看播到了哪个片段就够了，不用跟着每一帧
    val skipSegments = state.skipSegments
    val skipPreferences = state.skipPreferences
    LaunchedEffect(player, skipSegments, skipPreferences) {
        activeSegment = null
        val segments = skipSegments.filter { skipPreferences.modeOf(it.type) != SkipMode.NEVER }
        if (segments.isEmpty()) return@LaunchedEffect
        var previous: Long? = null
        while (true) {
            val position = player.currentPosition
            val segment = SkipSegments.active(segments, position)
            // 还在加载、在换显示模式时不跳，等真的播起来
            val playing = player.isPlaying
            val skipped = playing && segment != null && scrubTarget == null && skipPreferences.modeOf(segment.type) == SkipMode.AUTO &&
                SkipSegments.reachedByPlaying(segment, previous, position) && onAutoSkip(segment)
            activeSegment = segment.takeUnless { skipped }
            if (playing) previous = position
            delay(SEGMENT_POLL_MS)
        }
    }
    // 每进入一个片段提示一次，过一会儿自己收起；退回去再进来会再提示。控制栏或面板打开时收起，
    // 关上时还在片段里就再提示一次：跳过只能在提示显示时按确认键
    val overlayOpen = controlsVisible || panelVisible || infoVisible || pauseInfoVisible || keyHelpVisible
    LaunchedEffect(activeSegment, overlayOpen) {
        promptSegment = activeSegment.takeIf { !overlayOpen }
        if (promptSegment != null) {
            delay(SKIP_PROMPT_MS)
            promptSegment = null
        }
    }
    LaunchedEffect(scrubTarget) {
        if (scrubTarget != null) {
            delay(SCRUB_COMMIT_DELAY_MS)
            commitScrub()
        }
    }
    val screenReaderOn = isScreenReaderOn()
    // 焦点在下方的章节、剧集里时不自动收起，等选好或者按返回键
    LaunchedEffect(controlsVisible, state.isPlaying, scrubTarget, interactions, osdRow) {
        if (controlsVisible && state.isPlaying && scrubTarget == null && osdRow == null) {
            delay(if (screenReaderOn) SPOKEN_CONTROLS_TIMEOUT_MS else CONTROLS_TIMEOUT_MS)
            controlsVisible = false
        }
    }
    // 开着面板、在选章节或剧集、在拖动进度时不打扰；读屏开着时也不收起控制栏，念到一半焦点会被拿走
    val idlePaused = state.pauseInfo && !screenReaderOn && state.isPaused && !groupWaiting && !panelVisible && !infoVisible && !keyHelpVisible && osdRow == null && scrubTarget == null
    LaunchedEffect(idlePaused, interactions) {
        pauseInfoVisible = false
        if (idlePaused) {
            delay(PAUSE_INFO_DELAY_MS)
            controlsVisible = false
            pauseInfoVisible = true
        }
    }
    fun closeKeyHelp() {
        if (!keyHelpVisible) return
        keyHelpVisible = false
        onCloseKeyHelp()
    }

    // 音轨都解不了码时播放器照样播放画面，只是没有声音，要告诉用户。
    // 轨道信息在加载时就有了，等画面真正动起来再开始计时，免得提示在加载画面上就过去了
    val currentState by rememberUpdatedState(state)
    LaunchedEffect(Unit) {
        snapshotFlow {
            currentState.isPlaying && !currentState.isBuffering && hasNoPlayableAudio(currentState.audioOptions)
        }.first { it }
        noAudioNotice = true
        delay(NO_AUDIO_NOTICE_MS)
        noAudioNotice = false
    }
    // 第一次播放时，画面出来后先停下来显示按键说明；没按键、从手机或耳机接着播放时也收起
    LaunchedEffect(Unit) {
        snapshotFlow { currentState.isPlaying && !currentState.isBuffering }.first { it }
        if (!onOpenKeyHelp()) return@LaunchedEffect
        keyHelpVisible = true
        controlsVisible = false
        snapshotFlow { currentState.isPlaying }.first { !it }
        snapshotFlow { currentState.isPlaying }.first { it }
        closeKeyHelp()
    }
    LaunchedEffect(exitArmed) {
        if (exitArmed) {
            delay(EXIT_CONFIRM_WINDOW_MS)
            exitArmed = false
        }
    }
    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) osdRow = null
    }
    LaunchedEffect(controlsVisible, panelVisible, infoVisible, state.error) {
        // 等一帧，让控件先挂上焦点请求器
        withFrameNanos { }
        when {
            state.error != null -> Unit
            // 直接打开到章节那一排时，焦点由控制栏给到当前章节
            controlsVisible -> if (osdRow == null) seekBarFocus.tryRequestFocus()
            !panelVisible && !infoVisible -> rootFocus.tryRequestFocus()
        }
    }

    fun onBack() {
        when {
            state.error != null -> onExit()
            // Android 16 起返回键可能不当作按键发来，直接调到这里
            state.sleepPromptSeconds != null -> onDismissSleepPrompt()
            keyHelpVisible -> closeKeyHelp()
            pauseInfoVisible -> pauseInfoVisible = false
            panelVisible -> panel = panel?.parent
            infoVisible -> infoVisible = false
            scrubTarget != null -> scrubTarget = null
            controlsVisible && osdRow != null -> osdRow = null
            controlsVisible -> controlsVisible = false
            state.autoSkipped != null -> onUndoAutoSkip()
            promptSegment != null -> promptSegment = null
            exitArmed -> onExit()
            else -> exitArmed = true
        }
    }

    BackHandler(onBack = ::onBack)

    val item = state.item
    val spokenTitle = spokenList(item.seriesName.takeIf { item.type == MediaType.EPISODE }, episodeCode(item), item.name)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(rootFocus)
            // 控制栏收起时焦点在整个画面上。上面有别的内容时不能有文字，不然读屏会把焦点从面板拉回画面
            .then(if (controlsVisible || panelVisible || infoVisible || state.error != null) Modifier else Modifier.spokenAs(spokenTitle))
            .onPreviewKeyEvent { event ->
                interactions++
                val keyCode = event.nativeKeyEvent.keyCode
                when {
                    // 睡眠定时快到时按任意键都是“还在看”：取消定时，这个键不再做别的，松开时也收掉
                    // 播放出错时不显示提示，按键照常
                    state.sleepPromptSeconds != null && state.error == null && event.type == KeyEventType.KeyDown -> {
                        swallowKey = keyCode
                        onDismissSleepPrompt()
                        true
                    }
                    // 显示着按键说明时，任意键都是看完了；音量键之类照样交给系统
                    keyHelpVisible && state.error == null && event.type == KeyEventType.KeyDown && !isSystemKey(event) -> {
                        swallowKey = keyCode
                        closeKeyHelp()
                        true
                    }
                    // 显示着片名和简介时，任意键都先收起：能播放的键接着播放，返回键只收起，其他的打开控制栏
                    pauseInfoVisible && event.type == KeyEventType.KeyDown && !isSystemKey(event) -> {
                        swallowKey = keyCode
                        pauseInfoVisible = false
                        if (keyBindings.press[RemoteKeyBindings.canonical(keyCode)] in RESUME_ACTIONS) transport.play()
                        controlsVisible = event.key != Key.Back
                        true
                    }
                    // 一直按着也不当作快进
                    swallowKey == keyCode && (event.type == KeyEventType.KeyUp || event.nativeKeyEvent.repeatCount > 0) -> {
                        if (event.type == KeyEventType.KeyUp) swallowKey = null
                        true
                    }
                    // 面板和控制栏都在这个能获得焦点的容器里。Compose 把返回键当作“焦点移出这一组”，
                    // 焦点在面板里时第一次返回只会把焦点交给这个容器，BackHandler 收不到，所以先在这里接住
                    event.key == Key.Back -> {
                        if (event.type == KeyEventType.KeyUp && !event.nativeKeyEvent.isCanceled) onBack()
                        true
                    }
                    else -> state.error == null && (onTimeKey(event) || onBoundKey(event))
                }
            }
            .onKeyEvent { event ->
                // 控制栏和面板收起时，方向键和确认键按绑定执行；打开时它们用来移动焦点
                val keyCode = RemoteKeyBindings.canonical(event.nativeKeyEvent.keyCode)
                if (!RemoteKeyBindings.isNavigation(keyCode)) return@onKeyEvent false
                if (event.type == KeyEventType.KeyUp && keyPress.isPending(keyCode)) return@onKeyEvent dispatch(keyCode, event)
                if (controlsVisible || panelVisible || infoVisible || state.error != null) return@onKeyEvent false
                val prompt = promptSegment
                if (prompt != null && keyCode == RemoteKeyBindings.CONFIRM) {
                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                        keyPress.cancel()
                        skip(prompt)
                    }
                    return@onKeyEvent true
                }
                dispatch(keyCode, event)
            }
            .focusable(),
    ) {
        if (pauseInfoVisible) PauseInfoOverlay(state)
        if (keyHelpVisible) KeyHelpOverlay(RemoteKeyBindings.help(keyBindings), seekSeconds)
        if (controlsVisible && !panelVisible) {
            PlayerControls(
                state = state,
                player = player,
                scrubTarget = scrubTarget,
                seekBarFocus = seekBarFocus,
                onScrub = ::scrub,
                onSeekBarCenter = { if (scrubTarget != null) commitScrub() else togglePlay() },
                onTogglePlay = ::togglePlay,
                onStop = onExit,
                seekSeconds = seekSeconds,
                onSeekBy = ::seekBy,
                onPreviousEpisode = onPreviousEpisode,
                onNextEpisode = onNextEpisode,
                onOpenSubtitles = {
                    controlsVisible = false
                    panel = SidePanel.Subtitles
                },
                onOpenAudio = {
                    controlsVisible = false
                    panel = SidePanel.Audio
                },
                onOpenQuality = {
                    controlsVisible = false
                    panel = SidePanel.Quality
                },
                onOpenPicture = {
                    controlsVisible = false
                    panel = SidePanel.Picture
                },
                onOpenSpeed = {
                    controlsVisible = false
                    panel = SidePanel.Speed
                },
                onOpenSleepTimer = {
                    controlsVisible = false
                    panel = SidePanel.SleepTimer
                },
                onOpenJumpToTime = { openJumpToTime() },
                onOpenInfo = {
                    controlsVisible = false
                    infoVisible = true
                },
                row = osdRow,
                onRowChange = { osdRow = it },
                onSelectChapter = {
                    scrubTarget = null
                    transport.seekTo(it.startMillis)
                    controlsVisible = false
                },
                onSelectEpisode = {
                    onPlayEpisode(it)
                    controlsVisible = false
                },
                loadThumbnail = loadThumbnail,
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
        OnVideoPanelTheme {
            if (infoVisible) {
                PlaybackInfoPanel(
                    state = state,
                    diagnostics = diagnostics,
                    onUpload = onUploadDiagnostics,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            }
            when (panel) {
                SidePanel.Subtitles -> SubtitlePanel(
                    state = state,
                    onSelectSubtitle = onSelectSubtitle,
                    onSelectSecondarySubtitle = onSelectSecondarySubtitle,
                    onSubtitleDelayChange = onSubtitleDelayChange,
                    onSubtitleLookChange = onSubtitleLookChange,
                    onAddFromPhone = { panel = SidePanel.LocalSubtitles },
                    onSearchOnline = {
                        // 第一次打开按界面语言搜；搜过的话保留上次的结果
                        if (state.remoteSubtitles == null) onSearchSubtitles(SubtitleSearchLanguages.default(locale))
                        panel = SidePanel.SubtitleSearch
                    },
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
                SidePanel.LocalSubtitles -> LocalSubtitlePanel(
                    page = subtitlePage,
                    subtitles = state.localSubtitles,
                    onOpen = onOpenSubtitlePage,
                    onClose = onCloseSubtitlePage,
                    onDelete = onDeleteLocalSubtitle,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
                SidePanel.SubtitleSearch -> SubtitleSearchPanel(
                    search = state.remoteSubtitles,
                    onPickLanguage = { panel = SidePanel.SubtitleLanguages },
                    onRetry = { onSearchSubtitles(state.remoteSubtitles?.language ?: SubtitleSearchLanguages.default(locale)) },
                    onDownload = onDownloadSubtitle,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
                SidePanel.SubtitleLanguages -> SubtitleLanguagePanel(
                    selected = state.remoteSubtitles?.language,
                    onSelect = {
                        onSearchSubtitles(it)
                        panel = SidePanel.SubtitleSearch
                    },
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
                SidePanel.Audio -> AudioPanel(
                    state = state,
                    onSelect = onSelectAudio,
                    onNightModeChange = onNightModeChange,
                    onDialogueBoostChange = onDialogueBoostChange,
                    onStepVolumeBoost = onStepVolumeBoost,
                    onResetVolumeBoost = onResetVolumeBoost,
                    onAudioDelayChange = onAudioDelayChange,
                    passthrough = rememberPassthrough(diagnostics),
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
                SidePanel.JumpToTime -> JumpToTimePanel(
                    typed = typedTime,
                    onTypedChange = { typedTime = it },
                    durationMillis = player.duration.takeIf { it != C.TIME_UNSET && it > 0 },
                    confirmFocus = jumpFocus,
                    onJump = {
                        scrubTarget = null
                        transport.seekTo(it)
                        panel = null
                        controlsVisible = true
                    },
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
                SidePanel.Quality -> QualityPanel(
                    state = state,
                    onSelect = onSelectQuality,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
                SidePanel.Picture -> PicturePanel(
                    state = state,
                    onSelectSize = onSelectPictureSize,
                    onSelectDecoding = onSelectVideoDecoding,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
                SidePanel.Speed -> SpeedPanel(
                    speed = state.playbackSpeed,
                    onSelect = onSelectSpeed,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
                SidePanel.SleepTimer -> SleepTimerPanel(
                    timer = state.sleepTimer,
                    onSelect = onSelectSleepTimer,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
                null -> Unit
            }
        }
        // 提示平时放在顶部，免得挡住底部的字幕；控制栏打开时顶部是标题，提示放到画面中间
        // （控制栏上的上一集、下一集按钮也会出提示，比如“已经是第一集了”）
        val notice = state.notice
        val feedback = keyFeedback
        if (!infoVisible && (exitArmed || noAudioNotice || notice != null || feedback != null || groupWaiting)) {
            Column(
                modifier = when {
                    // 面板占着右边，提示放在左边剩下的地方
                    panelVisible ->
                        Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = KoiDimens.SafeAreaVertical, end = SidePanelWidth)
                    controlsVisible -> Modifier.align(Alignment.Center)
                    else -> Modifier.align(Alignment.TopCenter).padding(top = KoiDimens.SafeAreaVertical)
                },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (exitArmed) PlayerHint(stringResource(R.string.player_exit_hint))
                if (groupWaiting) PlayerHint(stringResource(R.string.player_group_waiting))
                if (noAudioNotice) PlayerHint(stringResource(R.string.player_no_audio))
                if (notice != null) PlayerHint(noticeText(notice, state))
                if (feedback != null) PlayerHint(keyFeedbackText(feedback, state))
            }
        }
        // 睡眠定时快到了：面板、控制栏开着时也提示，放在画面中间
        state.sleepPromptSeconds?.let { seconds ->
            if (state.error == null) {
                PlayerHint(
                    text = pluralStringResource(R.plurals.player_sleep_prompt, seconds, seconds),
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
        if (!overlayOpen && state.error == null) {
            val corner = Modifier
                .align(Alignment.BottomEnd)
                .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical)
            val prompt = promptSegment
            val autoSkipped = state.autoSkipped
            if (autoSkipped != null) {
                SkipPrompt(stringResource(autoSkipped.type.skippedLabelRes()), stringResource(R.string.player_skipped_hint), corner)
            } else if (prompt != null) {
                SkipPrompt(stringResource(prompt.type.skipLabelRes()), stringResource(R.string.player_skip_hint), corner)
            }
        }
        state.error?.let { ErrorOverlay(it, onRetry = onRetry, onExit = onExit) }
    }
}

/** 播放页右侧的面板。[parent] 是按返回键回到的面板，null 表示收起。 */
private enum class SidePanel {
    Subtitles,
    Audio,
    Quality,
    Speed,
    Picture,
    SleepTimer,

    /** 输入时间跳过去。 */
    JumpToTime,

    /** 从手机添加字幕，从字幕面板进入。 */
    LocalSubtitles,

    /** 在线字幕，从字幕面板进入。 */
    SubtitleSearch,

    /** 在线字幕的搜索语言。 */
    SubtitleLanguages,
    ;

    val parent: SidePanel?
        get() = when (this) {
            LocalSubtitles, SubtitleSearch -> Subtitles
            SubtitleLanguages -> SubtitleSearch
            else -> null
        }
}

/** 按键直接换了字幕、音轨或者调了字幕时间。[serial] 每次都不同，连按时提示重新计时。 */
private sealed interface KeyFeedback {
    val serial: Int

    data class Subtitle(val index: Int?, override val serial: Int) : KeyFeedback

    data class Audio(val index: Int, override val serial: Int) : KeyFeedback

    data class SubtitleDelay(override val serial: Int) : KeyFeedback

    data class NightMode(val enabled: Boolean, override val serial: Int) : KeyFeedback
}

@Composable
@ReadOnlyComposable
private fun TrackText.full(): String = joinWithDot(listOfNotNull(headline, supporting))

@Composable
private fun keyFeedbackText(feedback: KeyFeedback, state: PlayerUiState.Ready): String = when (feedback) {
    // 同语言的轨道常有好几条，名字后面带上格式、声道这些
    is KeyFeedback.Subtitle -> stringResource(
        R.string.player_key_subtitle,
        state.subtitleOptions.firstOrNull { it.track.index == feedback.index }?.let { subtitleTrackText(it.track).full() }
            ?: stringResource(R.string.player_subtitles_off),
    )
    is KeyFeedback.Audio -> stringResource(
        R.string.player_key_audio,
        state.audioOptions.firstOrNull { it.track.index == feedback.index }?.let { audioTrackText(it.track).full() }.orEmpty(),
    )
    is KeyFeedback.SubtitleDelay -> stringResource(
        R.string.player_key_subtitle_delay,
        stringResource(R.string.player_delay_value, formatSubtitleDelay(state.subtitleDelayMillis)),
    )
    is KeyFeedback.NightMode -> stringResource(if (feedback.enabled) R.string.player_key_night_mode_on else R.string.player_key_night_mode_off)
}

/** 进入片头、片尾等片段时，或者自动跳过之后，右下角的半透明小提示：[text] 是什么事，[hint] 是按哪个键。 */
@Composable
private fun SkipPrompt(text: String, hint: String, modifier: Modifier = Modifier) {
    // 半透明的小提示，不挡画面；和控制栏的按钮一样的底色
    Row(
        modifier = modifier
            .spokenNow(spokenList(text, hint))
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

/** 浮在画面上的一句提示。 */
@Composable
private fun noticeText(notice: PlayerNotice, state: PlayerUiState.Ready): String = when (notice) {
    PlayerNotice.NO_NEXT -> stringResource(R.string.player_no_next_episode)
    PlayerNotice.NO_PREVIOUS -> stringResource(R.string.player_no_previous_episode)
    PlayerNotice.LOOKUP_FAILED -> stringResource(R.string.player_episode_lookup_failed)
    PlayerNotice.QUEUE_UNSUPPORTED -> stringResource(R.string.player_queue_unsupported)
    PlayerNotice.BANDWIDTH_LOWERED -> stringResource(
        R.string.player_bandwidth_lowered,
        state.bandwidth?.let { MediaNumbers.bitrate(it) }.orEmpty(),
        streamQualityText(state.quality),
    )
    PlayerNotice.SLOW_DECODING_TRANSCODED -> stringResource(R.string.player_slow_decoding_transcoded)
    PlayerNotice.SLOW_DECODING -> stringResource(R.string.player_slow_decoding)
    PlayerNotice.SUBTITLE_DOWNLOADED -> stringResource(R.string.player_subtitle_downloaded)
    PlayerNotice.NO_SUBTITLE_LINE -> stringResource(R.string.player_no_subtitle_line)
    PlayerNotice.SUBTITLE_ADDED -> stringResource(R.string.player_subtitle_added_notice)
    PlayerNotice.SPEED_LOCKED_IN_GROUP -> stringResource(R.string.player_speed_locked)
    PlayerNotice.SWITCH_FAILED -> stringResource(
        when (state.switchError) {
            ServerError.TRANSCODE_NOT_ALLOWED -> R.string.player_switch_failed_not_allowed
            ServerError.UNREACHABLE -> R.string.player_switch_failed_unreachable
            else -> R.string.player_switch_failed
        },
    )
}

@Composable
private fun PlayerHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = modifier
            .spokenNow(text)
            .background(KoiTheme.colors.playerPanel, RoundedCornerShape(8.dp))
            .padding(horizontal = 24.dp, vertical = 12.dp),
    )
}

@Composable
private fun ErrorOverlay(error: PlayerError, onRetry: () -> Unit, onExit: () -> Unit) {
    val message = when (error) {
        is PlayerError.Load -> stringResource(error.error.loadErrorMessage())
        PlayerError.NoMedia -> stringResource(R.string.player_error_no_media)
        is PlayerError.Playback -> listOfNotNull(
            stringResource(error.kind.messageRes()),
            error.transcodeError?.let { stringResource(it.afterPlaybackErrorMessage(error.kind)) },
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
        primaryAction = if (error == PlayerError.NoMedia) null else StatusAction(stringResource(UiR.string.ui_retry), onRetry),
        secondaryAction = StatusAction(stringResource(R.string.player_back), onExit),
    )
}

/** 直接播放出错后才发现服务器也帮不上。解码出错时上一句已经说了设备解不了，这里不再重复。 */
private fun ServerError.afterPlaybackErrorMessage(kind: PlaybackErrorKind): Int = when {
    kind != PlaybackErrorKind.DECODER -> loadErrorMessage()
    this == ServerError.TRANSCODE_NOT_ALLOWED -> R.string.player_error_transcode_not_allowed
    this == ServerError.TRANSCODE_UNAVAILABLE -> R.string.player_error_transcode_unavailable
    else -> loadErrorMessage()
}

private fun PlaybackErrorKind.messageRes(): Int = when (this) {
    PlaybackErrorKind.NETWORK -> R.string.player_error_network
    PlaybackErrorKind.READ -> R.string.player_error_read
    PlaybackErrorKind.FILE -> R.string.player_error_file
    PlaybackErrorKind.DECODER -> R.string.player_error_decoder
    PlaybackErrorKind.AUDIO_OUTPUT -> R.string.player_error_audio_output
    PlaybackErrorKind.UNKNOWN -> R.string.player_error_unknown
}

/** 播放时不让电视进入屏保或息屏；暂停后恢复系统设置。 */
@Composable
private fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}

/** 加载和缓冲时的转圈。角度只在绘制时读取，转动时不会触发重组。 */
@Composable
private fun Spinner(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "spinner")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1_000, easing = LinearEasing)),
        label = "angle",
    )
    val color = MaterialTheme.colorScheme.onSurface
    Canvas(modifier = modifier.size(48.dp)) {
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 270f,
            useCenter = false,
            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

/** 播放页最后一次能播时的状态。只在重组时读写，不用通知界面。 */
private class LastReady {
    var state: PlayerUiState.Ready? = null
}

/** 当前音轨是不是直通给功放的。换音轨、插拔功放后过一会儿才变，面板开着时隔一会儿看一眼。 */
@Composable
private fun rememberPassthrough(diagnostics: PlaybackDiagnostics): Boolean {
    fun check() = diagnostics.snapshot().audio?.decoding is AudioDecoding.Passthrough
    val passthrough by produceState(remember(diagnostics) { check() }, diagnostics) {
        while (true) {
            delay(PASSTHROUGH_CHECK_MS)
            value = check()
        }
    }
    return passthrough
}

private const val PASSTHROUGH_CHECK_MS = 1_000L
