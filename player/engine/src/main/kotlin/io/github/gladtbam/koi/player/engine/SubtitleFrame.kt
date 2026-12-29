package io.github.gladtbam.koi.player.engine

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import io.github.peerless2012.ass.AssFrame
import io.github.peerless2012.ass.AssTexType
import java.util.concurrent.atomic.AtomicInteger

/**
 * libass 画好的一帧字幕：一组只有透明度的小图，各带位置和颜色。坐标按 libass 排版用的尺寸
 * [frameWidth] × [frameHeight]，画的时候按字幕层缓冲区的大小缩放。
 *
 * 图存成纹理，预渲染线程和显示线程的 GL 上下文共享纹理；预渲染线程没有 GL 时存成位图，
 * 由显示线程画的时候临时上传。引用计数归零时删除纹理，调用的线程要有同一组共享上下文。
 */
internal class SubtitleFrame private constructor(
    val frameWidth: Int,
    val frameHeight: Int,
    val x: IntArray,
    val y: IntArray,
    val width: IntArray,
    val height: IntArray,
    /** libass 的颜色 RRGGBBAA，AA 是透明度：0 不透明。 */
    val color: IntArray,
    private val textures: IntArray?,
    private val bitmaps: Array<Bitmap>?,
    override val bytes: Long,
    /** 拼起来的帧不自己持有纹理，引用着拼进来的帧，见 [compose]。 */
    private val parts: List<SubtitleFrame> = emptyList(),
    /**
     * 有第二条字幕时，libass 画的两条字幕没挪之前的范围，显示线程上屏后告诉界面，见 [SecondarySubtitles]。
     * 没有第二条字幕时为 null。
     */
    val layouts: SubtitleLayouts? = null,
) : SharedFrame {

    private val refs = AtomicInteger(1)

    val count: Int
        get() = x.size

    /** 第 [index] 张图的纹理；没有预先上传的话返回 0，用 [bitmapAt] 临时上传。 */
    fun textureAt(index: Int): Int = textures?.get(index) ?: 0

    fun bitmapAt(index: Int): Bitmap? = bitmaps?.get(index)

    /**
     * 这一帧的字幕在画面上的范围，按上下两半分开。高过画面 [TALL_IMAGE_FRACTION] 的图（整屏的遮罩、画框之类）不算：
     * 它们不是一行行的字，算进去会把整条字幕当成占满了画面。
     */
    val layout: SubtitleLayout by lazy(LazyThreadSafetyMode.NONE) {
        if (count == 0 || frameWidth <= 0 || frameHeight <= 0) return@lazy SubtitleLayout.EMPTY
        val w = frameWidth.toFloat()
        val h = frameHeight.toFloat()
        SubtitleLayout.of(
            (0 until count)
                .filter { !isTall(height[it], frameHeight) }
                .map { SubtitleBox(x[it] / w, y[it] / h, (x[it] + width[it]) / w, (y[it] + height[it]) / h) },
        )
    }

    override fun retain() {
        if (this !== EMPTY) refs.incrementAndGet()
    }

    override fun release() {
        if (this === EMPTY) return
        val left = refs.decrementAndGet()
        check(left >= 0) { "Subtitle frame released too many times" }
        if (left != 0) return
        if (parts.isNotEmpty()) {
            parts.forEach { it.release() }
        } else {
            textures?.let { GLES20.glDeleteTextures(it.size, it, 0) }
        }
    }

    /** 拼进 [compose] 的一帧，上半、下半的图各往下挪多少像素（负数往上）。 */
    class Part(val frame: SubtitleFrame, val topDy: Int = 0, val bottomDy: Int = 0)

    companion object {
        /** 没有字幕。所有空帧都是这一个对象，显示线程靠它判断屏幕已经是空的。 */
        val EMPTY = SubtitleFrame(0, 0, IntArray(0), IntArray(0), IntArray(0), IntArray(0), IntArray(0), null, null, 0)

        /** 高于画面这个比例的图不算进 [layout]，[compose] 时也不挪动。 */
        const val TALL_IMAGE_FRACTION = 0.35f

        /** 整屏的遮罩、画框之类的图：不是一行行的字，排版时不算、避让时也不挪。 */
        internal fun isTall(imageHeight: Int, frameHeight: Int): Boolean =
            imageHeight > frameHeight * TALL_IMAGE_FRACTION

        /**
         * 把几帧拼成一帧，各自按上下两半挪动（中心在中线以上的图算上半）；很高的图（[isTall]）不挪。几帧要按同样的尺寸排版。
         * 新的一帧引用着拼进来的帧，不复制纹理；调用方原有的引用不变。都是空帧时返回 [EMPTY]（不带 [layouts]）。
         */
        fun compose(parts: List<Part>, layouts: SubtitleLayouts?): SubtitleFrame {
            val used = parts.filter { it.frame.count > 0 }
            // 空帧都用同一个对象，显示线程靠它判断屏幕是空的
            if (used.isEmpty()) return EMPTY
            val frameWidth = used.firstOrNull()?.frame?.frameWidth ?: 0
            val frameHeight = used.firstOrNull()?.frame?.frameHeight ?: 0
            check(used.all { it.frame.frameWidth == frameWidth && it.frame.frameHeight == frameHeight }) {
                "Subtitle frames to compose must share one layout size"
            }
            val total = used.sumOf { it.frame.count }
            val x = IntArray(total)
            val y = IntArray(total)
            val width = IntArray(total)
            val height = IntArray(total)
            val color = IntArray(total)
            // 同一个预渲染线程画的帧，要么都有纹理，要么都是位图
            val withTextures = used.all { it.frame.textures != null }
            val textures = if (withTextures) IntArray(total) else null
            val bitmaps = if (withTextures) null else arrayOfNulls<Bitmap>(total)
            var at = 0
            for (part in used) {
                val frame = part.frame
                val half = frame.frameHeight / 2f
                for (i in 0 until frame.count) {
                    val isTop = frame.y[i] + frame.height[i] / 2f < half
                    val dy = when {
                        isTall(frame.height[i], frame.frameHeight) -> 0
                        isTop -> part.topDy
                        else -> part.bottomDy
                    }
                    x[at] = frame.x[i]
                    y[at] = frame.y[i] + dy
                    width[at] = frame.width[i]
                    height[at] = frame.height[i]
                    color[at] = frame.color[i]
                    if (textures != null) textures[at] = frame.textureAt(i) else bitmaps!![at] = frame.bitmapAt(i)
                    at++
                }
                frame.retain()
            }
            @Suppress("UNCHECKED_CAST")
            return SubtitleFrame(
                frameWidth = frameWidth,
                frameHeight = frameHeight,
                x = x,
                y = y,
                width = width,
                height = height,
                color = color,
                textures = textures,
                bitmaps = bitmaps as Array<Bitmap>?,
                bytes = used.sumOf { it.frame.bytes },
                parts = used.map { it.frame },
                layouts = layouts,
            )
        }

        /** 已经上传好纹理的一帧，每张图是 [boxes] 里的 x、y、宽、高。测试排版用，不碰 GL。 */
        internal fun ofTextures(frameWidth: Int, frameHeight: Int, boxes: List<IntArray>): SubtitleFrame =
            SubtitleFrame(
                frameWidth = frameWidth,
                frameHeight = frameHeight,
                x = IntArray(boxes.size) { boxes[it][0] },
                y = IntArray(boxes.size) { boxes[it][1] },
                width = IntArray(boxes.size) { boxes[it][2] },
                height = IntArray(boxes.size) { boxes[it][3] },
                color = IntArray(boxes.size),
                textures = IntArray(boxes.size) { it + 1 },
                bitmaps = null,
                bytes = 0,
            )

        /**
         * 把 libass 的输出转成一帧。[type] 是 [TEXTURE][AssTexType.TEXTURE] 时纹理已经由 libass 建好；
         * 是位图时，[uploadBitmaps] 为 true 就在当前线程上传成纹理并回收位图，否则保留位图。
         */
        fun from(
            assFrame: AssFrame,
            frameWidth: Int,
            frameHeight: Int,
            type: AssTexType,
            uploadBitmaps: Boolean,
        ): SubtitleFrame {
            val images = assFrame.images.orEmpty().filter { image ->
                image.w > 0 && image.h > 0 && (if (type == AssTexType.TEXTURE) image.tex > 0 else image.bitmap != null)
            }
            if (images.isEmpty()) return EMPTY
            val textures = when {
                type == AssTexType.TEXTURE -> IntArray(images.size) { images[it].tex }
                uploadBitmaps -> IntArray(images.size) { index ->
                    val bitmap = requireNotNull(images[index].bitmap)
                    uploadAlphaTexture(bitmap).also { bitmap.recycle() }
                }
                else -> null
            }
            return SubtitleFrame(
                frameWidth = frameWidth,
                frameHeight = frameHeight,
                x = IntArray(images.size) { images[it].x },
                y = IntArray(images.size) { images[it].y },
                width = IntArray(images.size) { images[it].w },
                height = IntArray(images.size) { images[it].h },
                color = IntArray(images.size) { images[it].color },
                textures = textures,
                bitmaps = if (textures == null) Array(images.size) { requireNotNull(images[it].bitmap) } else null,
                bytes = images.sumOf { it.w.toLong() * it.h },
            )
        }

        /** 只有透明度的位图上传成 GL_ALPHA 纹理，线性过滤，缩放画的时候边缘平滑。 */
        fun uploadAlphaTexture(bitmap: Bitmap): Int {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            return ids[0]
        }
    }
}
