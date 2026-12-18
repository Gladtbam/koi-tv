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
) : SharedFrame {

    private val refs = AtomicInteger(1)

    val count: Int
        get() = x.size

    /** 第 [index] 张图的纹理；没有预先上传的话返回 0，用 [bitmapAt] 临时上传。 */
    fun textureAt(index: Int): Int = textures?.get(index) ?: 0

    fun bitmapAt(index: Int): Bitmap? = bitmaps?.get(index)

    override fun retain() {
        if (this !== EMPTY) refs.incrementAndGet()
    }

    override fun release() {
        if (this === EMPTY) return
        val left = refs.decrementAndGet()
        check(left >= 0) { "Subtitle frame released too many times" }
        if (left == 0) textures?.let { GLES20.glDeleteTextures(it.size, it, 0) }
    }

    companion object {
        /** 没有字幕。所有空帧都是这一个对象，显示线程靠它判断屏幕已经是空的。 */
        val EMPTY = SubtitleFrame(0, 0, IntArray(0), IntArray(0), IntArray(0), IntArray(0), IntArray(0), null, null, 0)

        /**
         * 把 libass 的输出转成一帧。[type] 是 [TEXTURE][AssTexType.TEXTURE] 时纹理已经由 libass 建好；
         * 是位图时，[uploadBitmaps] 为 true 就在当前线程上传成纹理并回收位图，否则保留位图。
         */
        fun from(assFrame: AssFrame, frameWidth: Int, frameHeight: Int, type: AssTexType, uploadBitmaps: Boolean): SubtitleFrame {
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
