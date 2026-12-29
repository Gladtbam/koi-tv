package io.github.gladtbam.koi.feature.player

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.get
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// 从 Surface 里把画面复制出来，截图和量黑边都用

private const val TAG = "KoiSurfaceCopy"

/** 横竖各看这么多个点，都是透明的就当作没有画面。 */
private const val BLANK_CHECK_GRID = 24

/** 播视频的那一个 Surface，不是 libass 的字幕层。 */
internal fun View.videoSurface(views: VideoViews): SurfaceView? = surfaceViews().firstOrNull { it !== views.libass }

/** 整个 Surface 缩放到和 [target] 一样大。系统不给复制、里面什么都没有时返回 false。 */
internal suspend fun SurfaceView.copyInto(target: Bitmap): Boolean {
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
internal suspend fun SurfaceView.copyVideoInto(target: Bitmap): Boolean = copyInto(target) && !target.isBlank()

private fun Bitmap.isBlank(): Boolean = (0 until BLANK_CHECK_GRID).all { row ->
    (0 until BLANK_CHECK_GRID).all { column ->
        this[width * column / BLANK_CHECK_GRID, height * row / BLANK_CHECK_GRID] == 0
    }
}

private fun View.surfaceViews(): Sequence<SurfaceView> = sequence {
    if (this@surfaceViews is SurfaceView) yield(this@surfaceViews)
    if (this@surfaceViews is ViewGroup) for (index in 0 until childCount) yieldAll(getChildAt(index).surfaceViews())
}
