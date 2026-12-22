package io.github.gladtbam.koi.player.engine

import android.util.Log
import io.github.peerless2012.ass.AssRender
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.roundToInt

/**
 * 画面放大后超出屏幕被裁掉时，画面的宽、高是看得见的那部分的几倍。没有裁掉时都是 1。画面居中，两边裁掉的一样多。
 */
data class PictureCrop(val width: Float = 1f, val height: Float = 1f) {

    /** libass 的边距：左右各 [horizontal]、上下各 [vertical]，负数表示画面伸出字幕画布多少像素。 */
    internal data class Margins(val horizontal: Int, val vertical: Int)

    internal fun margins(frameWidth: Int, frameHeight: Int) = Margins(
        horizontal = -((width - 1) / 2 * frameWidth).roundToInt(),
        vertical = -((height - 1) / 2 * frameHeight).roundToInt(),
    )

    companion object {
        val NONE = PictureCrop()
    }
}

/**
 * 画面被裁掉一部分时告诉 libass：画布只有看得见的那么大，画面四周还伸出去多少。
 * libass 据此让定位的特效字跟着画面走，对白仍然排在看得见的范围里。
 *
 * libass-android 没有提供这个设置，所以经 libkoiass.so 直接调用 libass。渲染器的指针和锁在 [AssRender] 里是私有字段，
 * 用反射取，Koi 的混淆规则保留了它们。
 */
internal object AssMargins {
    private const val TAG = "AssMargins"

    private val pointerField = field("nativeRender")
    private val lockField = field("lock")

    private fun field(name: String) = try {
        AssRender::class.java.getDeclaredField(name).apply { isAccessible = true }
    } catch (e: ReflectiveOperationException) {
        Log.w(TAG, "拿不到 libass 渲染器的 $name，裁掉画面时字幕只按看得见的范围排", e)
        null
    }

    /** 边距没变时 libass 什么也不做，可以每帧都调用。 */
    fun apply(render: AssRender, frameWidth: Int, frameHeight: Int, crop: PictureCrop) {
        if (!KoiAssLibrary.loaded || pointerField == null || lockField == null) return
        val margins = crop.margins(frameWidth, frameHeight)
        (lockField.get(render) as ReentrantLock).withLock {
            if (render.released) return
            nativeSet(pointerField.getLong(render), margins.horizontal, margins.vertical)
        }
    }

    @JvmStatic
    private external fun nativeSet(render: Long, horizontal: Int, vertical: Int)
}
