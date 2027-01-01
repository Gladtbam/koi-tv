package io.github.gladtbam.koi.feature.player

import androidx.annotation.OptIn
import androidx.compose.ui.unit.IntSize
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.player.engine.SubtitleLayouts
import io.github.gladtbam.koi.player.engine.SubtitlePlacement

/** 摆好的 Media3 字幕：画在原比例画面上的、画在整个屏幕上的，以及它们没挪之前在 libass 字幕层上的范围。 */
internal class PlacedCues(val video: List<Cue>, val fullFrame: List<Cue>, val layouts: SubtitleLayouts)

/**
 * 第一条字幕 [primary]、第二条 [secondary]（都是 Media3 画的），和 libass 画的 [libass] 一起按 [position] 摆。
 * 16:9 画布的图形字幕先换算到屏幕上（[screen]），再都换算到 libass 字幕层上来比，各层的位置见 [picture]。
 * 文字字幕的范围按 [metrics] 估算，图形字幕先放大到 [bitmapScale] 倍。
 */
@OptIn(UnstableApi::class)
internal fun placeCues(
    primary: List<Cue>,
    secondary: List<Cue>,
    libass: SubtitleLayouts,
    position: SecondarySubtitlePosition,
    screen: IntSize,
    picture: PictureLayout,
    metrics: TextCueMetrics,
    bottomLimit: Float,
    bitmapScale: Float,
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
            fullFrame.map { it.fittedToFullFrame(screen.width, screen.height) }.withBitmapsResized(bitmapScale)
        }
        val resized = inVideo.withBitmapsResized(bitmapScale)
        return resized.map { CuePlacement.onTallerLayer(it, picture.cueScale) } to fitted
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
