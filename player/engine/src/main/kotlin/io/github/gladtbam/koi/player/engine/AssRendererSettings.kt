package io.github.gladtbam.koi.player.engine

import android.util.Log
import io.github.peerless2012.ass.AssRender
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.roundToInt

/**
 * 画面和 libass 字幕画布不一样大时，两者的关系。
 *
 * 画面放大后超出屏幕被裁掉时，[width]、[height] 是画面的宽、高是看得见的那部分的几倍，没有裁掉时都是 1。
 * 画面居中，两边裁掉的一样多。画布往下伸进黑边时，[bottomBar] 是黑边占画布高度的比例，这时上下没有裁掉。
 */
data class PictureCrop(val width: Float = 1f, val height: Float = 1f, val bottomBar: Float = 0f) {

    /** libass 的边距：左右各 [horizontal]、上面 [top]、下面 [bottom]。正数是黑边，负数表示画面伸出画布多少像素。 */
    internal data class Margins(val horizontal: Int, val top: Int, val bottom: Int)

    internal fun margins(frameWidth: Int, frameHeight: Int): Margins {
        val vertical = -((height - 1) / 2 * frameHeight).roundToInt()
        return Margins(
            horizontal = -((width - 1) / 2 * frameWidth).roundToInt(),
            top = vertical,
            bottom = if (bottomBar > 0f) (bottomBar * frameHeight).roundToInt() else vertical,
        )
    }

    companion object {
        val NONE = PictureCrop()
    }
}

/**
 * libass-android 没有提供的渲染器设置，经 libkoiass.so 直接调用 libass。渲染器的指针和锁在 [AssRender] 里是私有字段，
 * 用反射取，Koi 的混淆规则保留了它们。值没变时 libass 什么也不做，可以每帧都设。
 */
internal object AssRendererSettings {
    private const val TAG = "AssRendererSettings"

    private val pointerField = field("nativeRender")
    private val lockField = field("lock")

    private fun field(name: String) = try {
        AssRender::class.java.getDeclaredField(name).apply { isAccessible = true }
    } catch (e: ReflectiveOperationException) {
        Log.w(TAG, "拿不到 libass 渲染器的 $name，字幕不能跟着画面裁剪，也不能缩放", e)
        null
    }

    /**
     * 告诉 libass 画面在画布上的位置：四周伸出去多少，或者下面有多高的黑边。
     * libass 据此让定位的特效字跟着画面走，对白排在整个画布的范围里：不会跑到屏幕外，有黑边时落到黑边里。
     */
    fun setCrop(render: AssRender, frameWidth: Int, frameHeight: Int, crop: PictureCrop) {
        val margins = crop.margins(frameWidth, frameHeight)
        withPointer(render) { nativeSetMargins(it, margins.horizontal, margins.top, margins.bottom) }
    }

    /** 对白放大到 [scale] 倍，1 是原来的大小。带定位、裁剪、绘图标签的特效字不变，仍然和画面对得上。 */
    fun setDialogueScale(render: AssRender, scale: Float) =
        withPointer(render) { nativeSetDialogueScale(it, scale.toDouble()) }

    private inline fun withPointer(render: AssRender, block: (Long) -> Unit) {
        if (!KoiAssLibrary.loaded || pointerField == null || lockField == null) return
        (lockField.get(render) as ReentrantLock).withLock {
            if (!render.released) block(pointerField.getLong(render))
        }
    }

    @JvmStatic
    private external fun nativeSetMargins(render: Long, horizontal: Int, top: Int, bottom: Int)

    @JvmStatic
    private external fun nativeSetDialogueScale(render: Long, scale: Double)
}
