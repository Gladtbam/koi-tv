package io.github.gladtbam.koi.player.engine

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.PlayerMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 交去显示的一帧。[serial] 每帧加一：重新显示同一帧时也看得出来。 */
internal data class ShownFrame(val serial: Int, val timeUs: Long)

/** [FrameAdvancer.Advance] 的结果。 */
internal enum class AdvanceResult {
    SHOWN,

    /** 已经是最后一帧。 */
    ENDED,

    /** 渲染器走不了，比如后面的还没缓冲。 */
    FAILED,
}

/**
 * 暂停时让视频渲染器单独往前走一帧，播放器的位置不动。
 *
 * 解码器里已经有接下来的几帧，走一帧只是把下一帧显示出来，不用像跳转那样从上一个关键帧重新解码，弱设备上也快；
 * 显示的就是紧接着的那一帧，和帧率无关，帧率会变的片子也不会漏帧。声音、缓冲都不受影响。
 *
 * 走过以后视频比播放器的位置靠前，字幕渲染器按 [positionUs] 显示，libass 字幕本来就按每一帧的时间画。
 * 要接着播放时，先让播放器跳到画面上这一帧，见 [FrameStepper.sync]。
 *
 * 除了 [shown] 和 [timeline]，都只在播放线程上用。
 */
internal class FrameAdvancer(
    /** 在播放线程上过这么多毫秒再执行。 */
    private val post: (delayMillis: Long, action: () -> Unit) -> Unit = { delayMillis, action ->
        Handler(checkNotNull(Looper.myLooper())).postDelayed(action, delayMillis)
    },
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
) : PlayerMessage.Target {

    /** 发给播放线程的请求：往前走一帧。 */
    class Advance {
        val result = CompletableDeferred<AdvanceResult>()
    }

    /** 发给播放线程的请求：处理完之前的操作（比如暂停）后，画面上是哪一帧。 */
    class Settle {
        val frame = CompletableDeferred<ShownFrame?>()
    }

    val timeline = FrameTimeline()

    private val _shown = MutableStateFlow<ShownFrame?>(null)

    /** 最近交去显示的一帧。 */
    val shown: StateFlow<ShownFrame?> = _shown.asStateFlow()

    /** 视频比播放器的位置靠前时，画面上这一帧的渲染器时间（加了流的偏移）；没有时为 null。 */
    @Volatile
    var positionUs: Long? = null
        private set

    private var renderer: FrameAdvancingRenderer? = null
    private var pending: Advance? = null
    private var deadline = 0L
    private val followers = mutableListOf<() -> Unit>()

    /** 卡住后要多攒一会儿时先不让播放器接着放。 */
    val hold = PlaybackHold()

    /** 正在等下一帧。这时视频渲染器说自己没准备好，不能让播放器当成卡住了。 */
    val isAdvancing: Boolean get() = pending != null

    /** 往前走了一帧以后调用 [follower]，让字幕跟上：暂停时播放器每秒才渲染一次。 */
    fun addFollower(follower: () -> Unit) {
        followers += follower
    }

    override fun handleMessage(messageType: Int, message: Any?) {
        when (message) {
            is Advance -> advance(message)
            is Settle -> message.frame.complete(_shown.value)
        }
    }

    fun onEnabled(renderer: FrameAdvancingRenderer) {
        cancel()
        this.renderer = renderer
        timeline.restart()
    }

    fun onDisabled(renderer: FrameAdvancingRenderer) {
        if (this.renderer !== renderer) return
        cancel()
        this.renderer = null
    }

    /** 跳转了，或者接着播放了：视频又跟着播放器的位置走。 */
    fun cancel() {
        positionUs = null
        finish(AdvanceResult.FAILED)
    }

    /** 渲染器把一帧交去显示时调用；[rendererTimeUs] 是加了流的偏移的时间。 */
    fun onFrame(timeUs: Long, rendererTimeUs: Long) {
        timeline.onShown(timeUs)
        _shown.value = ShownFrame((_shown.value?.serial ?: 0) + 1, timeUs)
        if (pending == null) return
        positionUs = rendererTimeUs
        finish(AdvanceResult.SHOWN)
        followers.forEach { it() }
    }

    private fun advance(request: Advance) {
        val renderer = renderer
        val frame = _shown.value
        if (renderer == null || frame == null || pending != null) {
            request.result.complete(AdvanceResult.FAILED)
            return
        }
        // 比画面上这一帧晚一点点，下一个出来的就是下一帧
        val target = renderer.rendererTimeUs(frame.timeUs) + 1
        if (renderer.hasShownAll) {
            request.result.complete(AdvanceResult.ENDED)
            return
        }
        if (!renderer.canAdvanceTo(target)) {
            request.result.complete(AdvanceResult.FAILED)
            return
        }
        pending = request
        deadline = elapsedRealtime() + TIMEOUT_MS
        positionUs = target
        guarded { renderer.moveTo(target) }
        pump(request, renderer, target)
    }

    /** 暂停时播放器每秒才让渲染器做一次事，这里自己催着它，直到下一帧出来。 */
    private fun pump(request: Advance, renderer: FrameAdvancingRenderer, target: Long) {
        // 出来了，或者中途跳转了
        if (pending !== request) return
        guarded { renderer.renderAt(target, elapsedRealtime() * 1000) }
        if (pending !== request) return
        when {
            renderer.hasShownAll -> finish(AdvanceResult.ENDED)
            elapsedRealtime() >= deadline -> finish(AdvanceResult.FAILED)
            else -> post(PUMP_INTERVAL_MS) { pump(request, renderer, target) }
        }
    }

    /**
     * 这里不在播放器的循环里，抛出去没人接，会让整个应用崩溃。出错就算走不了，改用跳转；
     * 解码器真的坏了的话，播放器自己渲染时照样会报错。
     */
    private inline fun guarded(action: () -> Unit) {
        try {
            action()
        } catch (e: ExoPlaybackException) {
            Log.w(TAG, "Advancing one frame failed", e)
            finish(AdvanceResult.FAILED)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Advancing one frame failed", e)
            finish(AdvanceResult.FAILED)
        }
    }

    private fun finish(result: AdvanceResult) {
        val request = pending ?: return
        pending = null
        request.result.complete(result)
    }

    private companion object {
        const val TAG = "KoiFrameStep"
        const val PUMP_INTERVAL_MS = 4L

        /** 软解一帧最慢也就一两百毫秒；等这么久还没有，多半是后面的没缓冲。 */
        const val TIMEOUT_MS = 1_500L
    }
}
