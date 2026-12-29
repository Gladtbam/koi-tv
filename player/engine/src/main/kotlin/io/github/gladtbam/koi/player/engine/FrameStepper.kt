package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

/** 走一帧的结果。 */
enum class FrameStepResult {
    SHOWN,

    /** 已经是第一帧或者最后一帧。 */
    NO_FRAME,

    /** 等了很久也没有画面，比如断网了。 */
    FAILED,
}

/** [FrameStepper] 要用到的播放器操作。 */
internal interface SteppedPlayer {
    val positionMillis: Long

    /** 不知道时为 null。 */
    val durationMillis: Long?

    fun seekTo(positionMillis: Long)

    /** 在播放线程上把 [request] 交给 [FrameAdvancer]。 */
    fun send(request: Any)
}

internal class ExoSteppedPlayer(private val player: ExoPlayer, private val advancer: FrameAdvancer) : SteppedPlayer {
    override val positionMillis: Long get() = player.currentPosition
    override val durationMillis: Long? get() = player.duration.takeIf { it != C.TIME_UNSET }

    override fun seekTo(positionMillis: Long) = player.seekTo(positionMillis)

    override fun send(request: Any) {
        player.createMessage(advancer).setPayload(request).send()
    }
}

/**
 * 暂停时一帧一帧地前进、后退，ASS 字幕画的正是那一帧的。在主线程上使用，同一时间只走一步，暂停由外面负责。
 *
 * 前进时让渲染器直接显示下一帧，见 [FrameAdvancer]；它走不了（后面的没缓冲）才跳转。后退只能跳转，从上一个关键帧重新解码：
 * 上一帧在哪从 [FrameTimeline] 里查，查不到时按帧间隔往前估，落地后再对一次。
 */
class FrameStepper internal constructor(private val advancer: FrameAdvancer, private val player: SteppedPlayer) {

    /** 画面上这一帧的时间；还没出画面时为 null。 */
    val shownMillis: Flow<Long?> =
        advancer.shown.map { frame -> frame?.let { it.timeUs / 1000 } }.distinctUntilChanged()

    /** 画面比播放器的位置靠前时，画面在哪；没有时为 null，照播放器的位置。 */
    val aheadMillis: Long? get() = if (advancer.positionUs == null) {
        null
    } else {
        advancer.shown.value?.let { it.timeUs / 1000 }
    }

    suspend fun step(forward: Boolean): FrameStepResult {
        val settle = FrameAdvancer.Settle()
        player.send(settle)
        val frame = settle.frame.awaitOrNull(MESSAGE_TIMEOUT_MS) ?: return FrameStepResult.FAILED
        return if (forward) stepForward(frame) else stepBack(frame)
    }

    /** 让播放器跳到画面上这一帧，接着播放、换播放方式都从这里开始。画面和播放器的位置一致时不动。 */
    fun sync() {
        aheadMillis?.let(::seekPlayer)
    }

    private suspend fun stepForward(frame: ShownFrame): FrameStepResult {
        val request = FrameAdvancer.Advance()
        player.send(request)
        when (request.result.awaitOrNull(MESSAGE_TIMEOUT_MS)) {
            AdvanceResult.SHOWN -> return FrameStepResult.SHOWN
            AdvanceResult.ENDED -> return FrameStepResult.NO_FRAME
            AdvanceResult.FAILED, null -> Unit
        }
        val target = frame.timeUs / 1000 + 1
        // 跳到片尾就算播完了，会换到下一集
        if (player.durationMillis?.let { target >= it } == true) return FrameStepResult.NO_FRAME
        val landed = seek(target) { it.timeUs > frame.timeUs }
        if (landed != null) return FrameStepResult.SHOWN
        // 后面没有画面了，留在原来这一帧
        seekPlayer(frame.timeUs / 1000)
        return FrameStepResult.FAILED
    }

    private suspend fun stepBack(frame: ShownFrame): FrameStepResult {
        advancer.timeline.previous(frame.timeUs)?.let { return stepBackTo(it, frame) }
        val interval = advancer.timeline.intervalUs() ?: DEFAULT_INTERVAL_US
        for (lookback in listOf(interval * 3 / 2) + LOOKBACKS_US) {
            val target = (frame.timeUs - lookback).coerceAtLeast(0) / 1000
            val landed = seek(target) ?: return FrameStepResult.FAILED
            // 现在从关键帧一路读过来了，前一帧在哪就知道了
            val previous = advancer.timeline.previous(frame.timeUs)
            when {
                previous != null && previous != landed.timeUs -> return stepBackTo(previous, frame)
                landed.timeUs < frame.timeUs -> return FrameStepResult.SHOWN
                target == 0L -> return FrameStepResult.NO_FRAME
            }
        }
        return FrameStepResult.NO_FRAME
    }

    private suspend fun stepBackTo(previousUs: Long, frame: ShownFrame): FrameStepResult =
        if (seek(previousUs / 1000) { it.timeUs < frame.timeUs } != null) {
            FrameStepResult.SHOWN
        } else {
            FrameStepResult.FAILED
        }

    /** 跳到 [positionMillis]，等 [wanted] 的一帧出来；一直没有时返回 null。 */
    private suspend fun seek(positionMillis: Long, wanted: (ShownFrame) -> Boolean = { true }): ShownFrame? {
        val serial = advancer.shown.value?.serial ?: 0
        seekPlayer(positionMillis)
        return withTimeoutOrNull(SEEK_TIMEOUT_MS) {
            advancer.shown.first { it != null && it.serial > serial && wanted(it) }
        }
    }

    /**
     * 播放器已经在这一毫秒上时不理会跳转，画面却可能已经往前走了几帧：提前一毫秒，显示的还是这一帧；
     * 在片头时先挪开再跳回来。
     */
    private fun seekPlayer(positionMillis: Long) {
        when {
            player.positionMillis != positionMillis -> player.seekTo(positionMillis)
            positionMillis > 0 -> player.seekTo(positionMillis - 1)
            else -> {
                player.seekTo(1)
                player.seekTo(0)
            }
        }
    }

    private suspend fun <T> CompletableDeferred<T>.awaitOrNull(timeoutMillis: Long): T? =
        withTimeoutOrNull(timeoutMillis) { await() }

    private companion object {
        /** 播放线程忙着初始化解码器时，消息也要等一会儿；[FrameAdvancer] 自己最多等 1.5 秒。 */
        const val MESSAGE_TIMEOUT_MS = 4_000L

        /** 弱设备从关键帧解到要的位置、网络慢时重新缓冲，都算在里面。 */
        const val SEEK_TIMEOUT_MS = 15_000L

        /** 帧太少、算不出间隔时按每秒 24 帧。 */
        const val DEFAULT_INTERVAL_US = 41_708L

        /** 按帧间隔往前找不到时（帧率会变，前面这一帧停了很久），再往前找这么远。 */
        val LOOKBACKS_US = listOf(500_000L, 5_000_000L)
    }
}
