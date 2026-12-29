package io.github.gladtbam.koi.feature.player

import android.app.Activity
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 按片源换屏幕的刷新率和分辨率：给播放页的窗口指定显示模式（`preferredDisplayModeId`），Android 6 起都能用，
 * 大多数电视盒子也只认这种方式。离开播放页时窗口没了，系统自动换回原来的模式。
 *
 * Android 11 起 Media3 会告诉系统视频的帧率，但系统只在能无缝切换时才换；这里明确要求换。
 */
internal fun Display.Mode.toSpec() = DisplayModeSpec(modeId, physicalWidth, physicalHeight, refreshRate)

internal class DisplayModeSwitcher(private val activity: Activity) {

    private val displayManager = activity.getSystemService(DisplayManager::class.java)

    /** 播放前的显示模式。每个片子都从它出发挑，不受上一个片子换成了什么影响。 */
    private var original: DisplayModeSpec? = null

    /** 换成适合 [target] 的模式；不用换、没有合适的，或者 [target] 为 null 时换回播放前的。在主线程上调用，要等电视出画面，最多几秒。 */
    suspend fun switchFor(target: DisplayTarget?): FrameRateSwitch {
        val display = activity.window.decorView.display
            ?: displayManager.getDisplay(Display.DEFAULT_DISPLAY)
            ?: return FrameRateSwitch.NoMatchingMode
        val current = display.mode.toSpec()
        val original = original ?: current.also { original = it }
        val modes = display.supportedModes.map { it.toSpec() }
        val choice = target?.let { RefreshRateMatcher.pick(it, original, modes) } ?: RefreshRateChoice.AlreadyMatching
        val wanted = (choice as? RefreshRateChoice.Switch)?.mode ?: original
        // 上一次还没换过去就不要了：现在的模式虽然对，不撤回的话过一会儿还是会换成上次要的
        val pending = activity.window.attributes.preferredDisplayModeId
        if (pending != 0 && pending != wanted.id && wanted.id == current.id) request(wanted)
        val result = if (wanted.id == current.id) {
            FrameRateSwitch.AlreadyMatching
        } else {
            switchTo(
                display.displayId,
                current,
                wanted,
            )
        }
        if (choice != RefreshRateChoice.NoMatchingMode) return result
        Log.i(TAG, "片源 $target，屏幕没有合适的模式：$modes")
        return FrameRateSwitch.NoMatchingMode
    }

    private suspend fun switchTo(displayId: Int, from: DisplayModeSpec, mode: DisplayModeSpec): FrameRateSwitch {
        Log.i(TAG, "切换显示模式 $from -> $mode")
        val resolution =
            "${mode.width}×${mode.height}".takeIf { mode.width != from.width || mode.height != from.height }
        val changed = withTimeoutOrNull(MODE_CHANGE_TIMEOUT_MS) {
            awaitMode(displayId, mode.id) { request(mode) }
        } != null
        if (!changed) {
            Log.w(TAG, "等了 $MODE_CHANGE_TIMEOUT_MS ms，屏幕没有换到 $mode")
            return FrameRateSwitch.NotApplied(mode.refreshRate, resolution)
        }
        // 系统报告换好了，电视的 HDMI 还要重新同步一会才出画面，免得开头一两秒只有声音
        delay(SETTLE_MS)
        return FrameRateSwitch.Switched(mode.refreshRate, resolution)
    }

    private fun request(mode: DisplayModeSpec) {
        val window = activity.window
        window.attributes = window.attributes.apply { preferredDisplayModeId = mode.id }
    }

    /** 先开始监听，再调用 [request]，等屏幕换到 [modeId]。 */
    private suspend fun awaitMode(displayId: Int, modeId: Int, request: () -> Unit) =
        suspendCancellableCoroutine { continuation ->
            fun isInMode() = displayManager.getDisplay(displayId)?.mode?.modeId == modeId
            val listener = object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(id: Int) = Unit

                override fun onDisplayRemoved(id: Int) = Unit

                override fun onDisplayChanged(id: Int) {
                    if (id == displayId && isInMode() && continuation.isActive) {
                        displayManager.unregisterDisplayListener(this)
                        continuation.resume(Unit)
                    }
                }
            }
            displayManager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
            continuation.invokeOnCancellation { displayManager.unregisterDisplayListener(listener) }
            request()
            if (isInMode() && continuation.isActive) {
                displayManager.unregisterDisplayListener(listener)
                continuation.resume(Unit)
            }
        }

    private companion object {
        const val TAG = "KoiDisplayMode"

        /** 等系统换好显示模式的时间。 */
        const val MODE_CHANGE_TIMEOUT_MS = 5_000L

        /** 换好后再等电视出画面的时间。 */
        const val SETTLE_MS = 1_500L
    }
}
