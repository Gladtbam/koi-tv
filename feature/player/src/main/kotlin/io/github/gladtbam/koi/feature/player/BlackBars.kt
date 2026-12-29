package io.github.gladtbam.koi.feature.player

import android.view.View
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.core.graphics.createBitmap
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** 做进了画面里的黑边：左右各占画面宽度的 [side]，上下各占画面高度的 [vertical]。 */
internal data class BlackBars(val side: Float = 0f, val vertical: Float = 0f) {
    companion object {
        val NONE = BlackBars()
    }
}

/** 量黑边量到哪一步了。 */
internal sealed interface BlackBarState {
    /** 已经量出来的；没量出来时当作没有。 */
    val bars: BlackBars get() = BlackBars.NONE

    data object Measuring : BlackBarState

    /** 这台设备截取不到视频画面，量不了。 */
    data object Unavailable : BlackBarState

    data class Measured(override val bars: BlackBars) : BlackBarState
}

/**
 * 从播放中截到的一张张小图里量黑边。
 *
 * 黑边里只要出现过内容，就不是黑边：宁可少裁，不裁掉画面。夜景的边缘也是黑的，看着像黑边，
 * 所以要有 [EVIDENCE] 张图在同一个地方有清楚的分界才算数。量好以后接着看：有的片子一部分场景没有黑边（IMAX），
 * 黑边里还可能有内嵌字幕，出现了就马上让出来，之后不再裁回去，免得画面来回缩放。
 */
internal class BlackBarMeter {
    private val vertical = Axis()
    private val side = Axis()
    private var lastFrame: Long? = null

    /**
     * 看一张 [width]×[height] 的图，[pixels] 是 ARGB。[time] 是画面的时间，同一帧看几次只算一次。
     */
    fun add(width: Int, height: Int, pixels: IntArray, time: Long): BlackBarState {
        if (time != lastFrame) {
            lastFrame = time
            look(width, height, pixels)
        }
        val tall = vertical.share ?: return BlackBarState.Measuring
        val wide = side.share ?: return BlackBarState.Measuring
        return BlackBarState.Measured(BlackBars(side = wide, vertical = tall))
    }

    private fun look(width: Int, height: Int, pixels: IntArray) {
        val rows = Lines(height, width) { row, at -> pixels[row * width + at] }
        // 整张都是黑的，看不出什么
        val top = rows.firstBright() ?: return
        val bottom = rows.lastBright()
        // 上下的黑边里左右都是黑的，不算在内
        val columns = Lines(width, bottom - top + 1) { column, at -> pixels[(top + at) * width + column] }
        val left = columns.firstBright() ?: return
        vertical.add(rows, top, bottom)
        side.add(columns, left, columns.lastBright())
    }

    /** 图里的一行行，或者一列列。 */
    private class Lines(val count: Int, private val length: Int, private val pixel: (line: Int, at: Int) -> Int) {
        fun firstBright(): Int? = (0 until count).firstOrNull(::isBright)

        fun lastBright(): Int = (count - 1 downTo 0).first(::isBright)

        /** 黑边里也有压缩留下的噪点，亮的不到百分之一不算有内容。 */
        private fun isBright(line: Int): Boolean =
            (0 until length).count { luma(pixel(line, it)) > BLACK } * 100 > length

        /** 从 [line] 往 [step] 的方向几行的平均亮度。 */
        fun brightness(line: Int, step: Int): Int {
            val lines = (1..EDGE_LINES).map { line + it * step }.filter { it in 0 until count }
            if (lines.isEmpty()) return 0
            return lines.sumOf { edge -> (0 until length).sumOf { luma(pixel(edge, it)) } } / (lines.size * length)
        }

        private fun luma(color: Int): Int =
            ((color shr 16 and 0xff) * 77 + (color shr 8 and 0xff) * 150 + (color and 0xff) * 29) shr 8
    }

    /** 上下，或者左右。两边按窄的那边算，画面还是居中的。 */
    private class Axis {
        /** 见过内容的地方离边最近是几行，和一共几行。 */
        private var narrowest = Int.MAX_VALUE
        private var count = 1
        private var evidence = 0

        fun add(lines: Lines, first: Int, last: Int) {
            count = lines.count
            val found = minOf(first, count - 1 - last)
            if (found < narrowest - 1) evidence = 0
            narrowest = minOf(narrowest, found)
            val clear = lines.brightness(first, 1) >= CONTENT && lines.brightness(last, -1) >= CONTENT
            if (clear && found <= narrowest + 1) evidence++
            if (evidence >= EVIDENCE) settled = true
        }

        /** 量好过以后，就一直信见过内容的地方。 */
        private var settled = false

        /** 每边占几分之几；还没量好时为 null。 */
        val share: Float?
            get() = when {
                narrowest == Int.MAX_VALUE -> null
                narrowest < count * NEGLIGIBLE -> 0f
                // 分界的那一行往往是半黑的，多裁一行
                settled -> (narrowest + 1f) / count
                else -> null
            }
    }

    companion object {
        /** 图的大小：上下多看一些，宽银幕的黑边在上下。 */
        const val WIDTH = 480
        const val HEIGHT = 540

        /** 要有这么多张图都量出一样的。 */
        const val EVIDENCE = 3

        /** 比它暗的是黑的。 */
        private const val BLACK = 24

        /** 分界里面几行的平均亮度至少要有这么多，才看得出是分界，不是画面自己暗。 */
        private const val CONTENT = 36
        private const val EDGE_LINES = 6

        /** 黑边不到画面的这么多就不管了。 */
        private const val NEGLIGIBLE = 0.012f
    }
}

/** 播放时隔一会儿看一眼 [player] 的画面，量它自带的黑边，结果放进 [views]。[enabled] 为 false 时不看。 */
@OptIn(UnstableApi::class)
@Composable
internal fun MeasureBlackBars(player: Player, views: VideoViews, enabled: Boolean) {
    val root = LocalView.current
    val meter = remember(player) {
        views.blackBars = BlackBarState.Measuring
        BlackBarMeter()
    }
    LaunchedEffect(player, enabled) {
        if (enabled) meter.measure(player, root, views)
    }
}

private suspend fun BlackBarMeter.measure(player: Player, root: View, views: VideoViews) {
    val picture = createBitmap(BlackBarMeter.WIDTH, BlackBarMeter.HEIGHT)
    val pixels = IntArray(picture.width * picture.height)
    var refused = 0
    try {
        while (refused < GIVE_UP_AFTER) {
            delay(if (views.blackBars == BlackBarState.Measuring) MEASURING_INTERVAL_MS else WATCHING_INTERVAL_MS)
            val time = player.currentPosition
            if (player.playbackState != Player.STATE_READY || time <= 0) continue
            if (root.videoSurface(views)?.copyVideoInto(picture) != true) {
                refused++
                continue
            }
            refused = 0
            views.blackBars = withContext(Dispatchers.Default) {
                picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
                add(picture.width, picture.height, pixels, time)
            }
        }
        views.blackBars = BlackBarState.Unavailable
    } finally {
        picture.recycle()
    }
}

private const val MEASURING_INTERVAL_MS = 700L

/** 量好以后看得少一些：只为了发现黑边里又有了内容。 */
private const val WATCHING_INTERVAL_MS = 4_000L

/** 连着这么多次截不到画面就不试了。 */
private const val GIVE_UP_AFTER = 5
