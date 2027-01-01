package io.github.gladtbam.koi.feature.player

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.state.rememberPresentationState
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.fonts.BundledFonts
import io.github.gladtbam.koi.core.fonts.CjkVariant
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import io.github.gladtbam.koi.core.ui.applyTextSubtitleStyle
import io.github.gladtbam.koi.core.ui.rememberSubtitleTypeface
import io.github.gladtbam.koi.player.engine.KoiPlayback
import io.github.gladtbam.koi.player.engine.SubtitleLayouts
import io.github.gladtbam.koi.player.engine.SubtitlePlacement

/** 画面和字幕怎么显示。 */
@Immutable
internal data class VideoLook(
    /** SRT 等文字字幕的样式。 */
    val textStyle: TextSubtitleStyle = TextSubtitleStyle(),
    /** 字幕的大小和亮度。 */
    val subtitles: SubtitleLook = SubtitleLook(),
    val pictureSize: PictureSize = PictureSize.ORIGINAL,
    /** 上下有黑边时，对白放到下方的黑边里。 */
    val subtitlesInBlackBar: Boolean = false,
) {
    /** 要不要知道做进了画面里的黑边有多宽。 */
    val needsBlackBars: Boolean
        get() = subtitlesInBlackBar || pictureSize == PictureSize.TRIM || pictureSize == PictureSize.FILL
}

internal fun PlayerUiState.Ready.videoLook() = VideoLook(
    textStyle = textSubtitleStyle,
    subtitles = subtitleLook,
    pictureSize = pictureSize,
    subtitlesInBlackBar = subtitlesInBlackBar,
)

/**
 * 视频和字幕怎么放按 [look] 来，大小见 [PictureLayout]。libass 字幕层和画面看得见的部分一样大，
 * 字幕的位置才和画面对得上；Media3 画的字幕一直按原比例的画面放，只有 16:9 高清画布的图形字幕铺在整个屏幕上，
 * 见 [BitmapSubtitleLayout]。
 *
 * 对白放进黑边、画面上下有黑边时，两种字幕的层都往下伸到屏幕底边，没有定位的对白落到黑边里，
 * 带定位的还在画面上原来的地方。
 *
 * 有第二条字幕时，两条按设置摆开，见 [SubtitlePlacement]：这里挪 Media3 画的，libass 画的在字幕层里挪。
 * 控制栏打开时（[controlsTop] 不为 null），下半的字幕移到控制栏上方，同样两边各挪各的。
 * 文字字幕按设置的样式画，估算它们的范围时也按这个字号和底边距。Media3 画的字幕在这里调暗，
 * libass 画的在字幕层里调。各个 View 登记在 [views] 里，截图时用。
 */
@OptIn(UnstableApi::class)
@Composable
internal fun BoxScope.VideoLayer(
    playback: KoiPlayback,
    views: VideoViews,
    subtitleVariant: CjkVariant?,
    look: VideoLook,
    controlsTop: Float?,
) {
    val player = playback.player
    MeasureBlackBars(player, views, enabled = look.needsBlackBars)
    val bars = if (look.needsBlackBars) views.blackBars.bars else BlackBars.NONE
    val presentationState = rememberPresentationState(player)
    val cues by rememberCues(player)
    val secondaryCues by playback.secondarySubtitleCues.collectAsState()
    val showsHdr by playback.diagnostics.showsHdr.collectAsState()
    val brightness = look.subtitles.brightness(showsHdr)
    val libassLayouts = playback.libassSubtitleLayouts.collectAsState()
    // 没有 Media3 画的字幕时，libass 字幕挪来挪去和这里无关，不用跟着重组
    val libass by remember {
        derivedStateOf { if (cues.isEmpty() && secondaryCues.isEmpty()) SubtitleLayouts.EMPTY else libassLayouts.value }
    }
    var screenSize by remember { mutableStateOf(IntSize.Zero) }
    // 没选别的字体时，和界面、ASS 缺字体时用的是同一个内置字体
    val typeface = rememberSubtitleTypeface(look.textStyle, subtitleVariant ?: BundledFonts.defaultVariant())
    val aspect = presentationState.videoSizeDp?.let { if (it.height > 0) it.width / it.height else null }
    fun layoutOn(screen: IntSize) = PictureLayout.of(screen, aspect, look.pictureSize, look.subtitlesInBlackBar, bars)
    val picture = remember(screenSize, aspect, look, bars) { layoutOn(screenSize) }
    val metrics = remember(look.textStyle, typeface, picture) {
        val metrics = TextCueMetrics.of(look.textStyle).withFont(typeface)
        if (picture.barInPicture) metrics.atBottom() else metrics.onTallerLayer(picture.cueScale)
    }
    val libassTop = centeredTop(screenSize.height, picture.visible.height).toFloat()
    val bottomLimit = subtitleBottomLimit(controlsTop, screenSize.height, picture.libassLayer.height, libassTop)
    val placed = remember(cues, secondaryCues, libass, screenSize, picture, metrics, bottomLimit) {
        placeCues(
            cues,
            secondaryCues,
            libass,
            playback.secondarySubtitlePosition,
            screenSize,
            picture,
            metrics,
            bottomLimit,
        )
    }
    SideEffect {
        playback.setCueSubtitleLayouts(placed.layouts)
        playback.subtitleBottomLimit = bottomLimit
        playback.pictureCrop = picture.crop
        views.subtitlesOnWholeScreen = placed.fullFrame.isNotEmpty()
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
    AssSubtitles(playback, views, Modifier.centered(alignTo = { layoutOn(it).visible }) { layoutOn(it).libassLayer })
    CueSubtitles(
        cues = placed.video,
        views = views,
        typeface = typeface,
        textStyle = look.textStyle,
        brightnessPercent = brightness,
        metrics = metrics,
        modifier = Modifier.centered(alignTo = { layoutOn(it).fit }) { layoutOn(it).cueLayer },
    )
    FullFrameBitmapSubtitles(
        placed.fullFrame,
        views,
        brightness,
        Modifier.fillMaxSize().onSizeChanged { screenSize = it },
    )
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
        val fitted = if (screen == IntSize.Zero) {
            emptyList()
        } else {
            fullFrame.map { it.fittedToFullFrame(screen.width, screen.height) }
        }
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
private fun FullFrameBitmapSubtitles(
    cues: List<Cue>,
    views: VideoViews,
    brightnessPercent: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val subtitleView = remember { SubtitleView(context) }
    RegisterCueView(views, subtitleView)
    LaunchedEffect(subtitleView, brightnessPercent) { subtitleView.dimTo(brightnessPercent) }
    AndroidView(
        factory = { subtitleView },
        update = { it.setCues(cues) },
        modifier = modifier,
    )
}

/** 整个 View 的颜色按比例调暗，透明度不变，文字和图片字幕都适用。原亮度时不多占一块离屏缓冲。 */
private fun View.dimTo(brightnessPercent: Int) {
    val paint = dimPaint(brightnessPercent)
    setLayerType(if (paint == null) View.LAYER_TYPE_NONE else View.LAYER_TYPE_HARDWARE, paint)
}

/** 把颜色调暗到 [brightnessPercent]、透明度不变的画笔；原亮度时为 null。 */
internal fun dimPaint(brightnessPercent: Int): Paint? {
    if (brightnessPercent >= SubtitleLook.DEFAULT_PERCENT) return null
    val scale = brightnessPercent / 100f
    return Paint().apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(scale, scale, scale, 1f) })
    }
}

/** 截图时要自己画 [view]，见 [FrameCapture]。 */
@Composable
private fun RegisterCueView(views: VideoViews, view: View) {
    DisposableEffect(views, view) {
        views.cues += view
        onDispose { views.cues -= view }
    }
}

/** libass 字幕层。选中的字幕不是 ASS 时没有内容。 */
@Composable
private fun AssSubtitles(playback: KoiPlayback, views: VideoViews, modifier: Modifier = Modifier) {
    // 换了一次播放就重新建 View，叠加层绑定的是创建时的那次播放
    key(playback) {
        AndroidView(
            factory = { context -> playback.createAssSubtitleView(context).also { views.libass = it } },
            modifier = modifier,
        )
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
    views: VideoViews,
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
    RegisterCueView(views, subtitleView)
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
