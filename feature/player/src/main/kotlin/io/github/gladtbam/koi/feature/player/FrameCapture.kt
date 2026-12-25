package io.github.gladtbam.koi.feature.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.get
import androidx.core.graphics.withScale
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 截图的结果。 */
sealed interface Captured {
    /** [bitmap] 用完要 `recycle`。 */
    class Picture(val bitmap: Bitmap) : Captured

    /** 系统不给看这个画面，或者还没有画面。 */
    data object Refused : Captured

    data object OutOfMemory : Captured
}

/** 播放页上能截的画面。 */
fun interface FrameSource {
    /** 截现在的画面，连同字幕，不含控制栏和面板。图最大 [maxPixels] 个像素。在主线程上调用。 */
    suspend fun capture(maxPixels: Int): Captured
}

/** 画面和字幕各在哪个 View 上，由 [VideoLayer] 登记。 */
internal class VideoViews {
    /** libass 的字幕层。 */
    var libass: View? = null

    /** Media3 画的字幕，从下到上。 */
    val cues = mutableListOf<View>()

    /** 现在有铺在整个屏幕上的图形字幕，可能落在黑边里。 */
    var subtitlesOnWholeScreen = false
}

/**
 * 截图里放多大一块、放大几倍。[region] 是屏幕上的一块，单位是像素；[scale] 是图和屏幕的比例。
 */
internal data class CaptureLayout(val region: IntRect, val scale: Float) {

    val size: IntSize get() = scaled(region).size

    /** 屏幕上的 [rect] 在图里的哪里。 */
    fun scaled(rect: IntRect): IntRect {
        val topLeft = rect.topLeft - region.topLeft
        return IntRect(
            offset = IntOffset((topLeft.x * scale).roundToInt(), (topLeft.y * scale).roundToInt()),
            size = IntSize((rect.width * scale).roundToInt().coerceAtLeast(1), (rect.height * scale).roundToInt().coerceAtLeast(1)),
        )
    }

    companion object {
        /**
         * 视频画面在 [video]，屏幕是 [screen]。只截画面看得见的部分；字幕伸进黑边时（[wholeScreen]）截整个屏幕，
         * 上下黑边一样宽，和电视上看到的一样。
         *
         * 按视频的分辨率截（[videoWidth] 是视频宽多少像素）。视频比屏幕小时按屏幕的，字幕是按屏幕的大小画的，
         * 缩到标清就看不清了。图和视频画面都不超过 [maxPixels] 个像素。画面不在屏幕上时返回 null。
         */
        fun of(screen: IntSize, video: IntRect, videoWidth: Int, wholeScreen: Boolean, maxPixels: Int): CaptureLayout? {
            val bounds = IntRect(IntOffset.Zero, screen)
            val visible = video.intersect(bounds)
            if (visible.width <= 0 || visible.height <= 0) return null
            val region = if (wholeScreen) bounds else visible
            // 画面放大时有一部分在屏幕外，复制时是整个画面一起复制的
            val pixels = maxOf(region.width.toLong() * region.height, video.width.toLong() * video.height)
            val limit = sqrt(maxPixels.toDouble() / pixels).toFloat()
            return CaptureLayout(region, minOf(maxOf(1f, videoWidth.toFloat() / video.width), limit))
        }
    }
}

/**
 * 用 PixelCopy 复制视频和 libass 字幕层，再把 Media3 画的字幕画上去。它们各在各的 Surface 上，
 * 整个窗口一起截时只有黑的。
 *
 * 中低端盒子的内存不多：一张 4K 的图 33 MB。能直接复制进结果的就不另外开一张，别的用完马上放掉。
 */
internal class FrameCapture(
    private val root: View,
    private val views: VideoViews,
    /** 视频宽多少像素；还不知道时为 0。 */
    private val videoWidth: () -> Int,
    /** Media3 画的字幕调暗到百分之几。 */
    private val brightnessPercent: () -> Int,
) : FrameSource {

    override suspend fun capture(maxPixels: Int): Captured = try {
        copy(maxPixels) ?: Captured.Refused
    } catch (e: OutOfMemoryError) {
        Log.w(TAG, "截图时内存不够", e)
        Captured.OutOfMemory
    }

    private suspend fun copy(maxPixels: Int): Captured? {
        val libass = views.libass as? SurfaceView
        val video = root.surfaceViews().firstOrNull { it !== libass } ?: return null
        val videoBounds = video.bounds()
        val libassBounds = libass?.bounds()
        val screen = IntSize(root.width, root.height)
        val layout = CaptureLayout.of(
            screen = screen,
            video = videoBounds,
            videoWidth = videoWidth(),
            // libass 的字幕层平时和画面看得见的部分一样大，字幕放进黑边时才更高
            wholeScreen = views.subtitlesOnWholeScreen || (libassBounds != null && libassBounds.bottom > minOf(videoBounds.bottom, screen.height) + 1),
            maxPixels = maxPixels,
        ) ?: return null
        val result = drawing { createBitmap(layout.size) }
        var done = false
        try {
            val canvas = Canvas(result)
            val target = layout.scaled(videoBounds)
            if (target == IntRect(IntOffset.Zero, layout.size)) {
                if (!video.copyVideoInto(result)) return null
            } else {
                val picture = drawing { createBitmap(target.size) }
                try {
                    if (!video.copyVideoInto(picture)) return null
                    drawing {
                        canvas.drawColor(android.graphics.Color.BLACK)
                        canvas.drawBitmap(picture, null, target.toAndroid(), SMOOTH)
                    }
                } finally {
                    picture.recycle()
                }
            }
            if (libass != null && libassBounds != null) drawLibass(canvas, libass, layout.scaled(libassBounds))
            drawCues(canvas, layout)
            done = true
            return Captured.Picture(result)
        } finally {
            if (!done) result.recycle()
        }
    }

    /** 没有 ASS 字幕时字幕层里什么都没有，复制不出来，不算出错。 */
    private suspend fun drawLibass(canvas: Canvas, view: SurfaceView, target: IntRect) {
        // 字幕层的缓冲区按档位可能比画面小，照它自己的大小复制，不多占内存
        val frame = view.holder.surfaceFrame
        if (frame.width() <= 0 || frame.height() <= 0) return
        val size = IntSize(frame.width(), frame.height())
        val subtitles = drawing { createBitmap(size) }
        try {
            if (view.copyInto(subtitles)) drawing { canvas.drawBitmap(subtitles, null, target.toAndroid(), SMOOTH) }
        } finally {
            subtitles.recycle()
        }
    }

    /** 1080p、4K 的图缩放一次要几十毫秒，不在主线程上做，免得控制栏卡一下。只有 View 必须在主线程上画。 */
    private suspend fun <T> drawing(block: () -> T): T = withContext(Dispatchers.Default) { block() }

    private fun drawCues(canvas: Canvas, layout: CaptureLayout) {
        // View 的调暗是由父 View 画的，单独画它时要自己加上
        val dim = dimPaint(brightnessPercent())
        views.cues.forEach { view ->
            val position = view.bounds()
            canvas.withScale(layout.scale, layout.scale) {
                translate((position.left - layout.region.left).toFloat(), (position.top - layout.region.top).toFloat())
                if (dim != null) saveLayer(0f, 0f, view.width.toFloat(), view.height.toFloat(), dim)
                view.draw(this)
                if (dim != null) restore()
            }
        }
    }

    /** 整个 Surface 缩放到和 [target] 一样大。系统不给复制、里面什么都没有时返回 false。 */
    private suspend fun SurfaceView.copyInto(target: Bitmap): Boolean {
        val result = withContext(Dispatchers.IO) {
            // 复制时会一直占着调用的线程，不能在主线程上。不能中途取消：还在往 [target] 里写，外面就把它放掉了
            suspendCoroutine { continuation ->
                try {
                    PixelCopy.request(this@copyInto, target, { continuation.resume(it) }, Handler(Looper.getMainLooper()))
                } catch (e: IllegalArgumentException) {
                    // Surface 刚好不在了
                    Log.w(TAG, "复制不了 Surface", e)
                    continuation.resume(PixelCopy.ERROR_SOURCE_INVALID)
                }
            }
        }
        if (result != PixelCopy.SUCCESS) Log.i(TAG, "PixelCopy 返回 $result")
        return result == PixelCopy.SUCCESS
    }

    /** 有的设备截不到视频时不报错，给一张全透明的，同样返回 false。 */
    private suspend fun SurfaceView.copyVideoInto(target: Bitmap): Boolean = copyInto(target) && !target.isBlank()

    private fun Bitmap.isBlank(): Boolean = (0 until BLANK_CHECK_GRID).all { row ->
        (0 until BLANK_CHECK_GRID).all { column -> this[width * column / BLANK_CHECK_GRID, height * row / BLANK_CHECK_GRID] == 0 }
    }

    private fun createBitmap(size: IntSize): Bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)

    private fun View.bounds(): IntRect {
        val own = IntArray(2).also(::getLocationInWindow)
        val base = IntArray(2).also(root::getLocationInWindow)
        return IntRect(IntOffset(own[0] - base[0], own[1] - base[1]), IntSize(width, height))
    }

    private fun IntRect.toAndroid() = Rect(left, top, right, bottom)

    private fun View.surfaceViews(): Sequence<SurfaceView> = sequence {
        if (this@surfaceViews is SurfaceView) yield(this@surfaceViews)
        if (this@surfaceViews is ViewGroup) for (index in 0 until childCount) yieldAll(getChildAt(index).surfaceViews())
    }

    private companion object {
        const val TAG = "KoiFrameCapture"

        /** 横竖各看这么多个点，都是透明的就当作没有画面。 */
        const val BLANK_CHECK_GRID = 24
        val SMOOTH = Paint(Paint.FILTER_BITMAP_FLAG)
    }
}
