package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.player.engine.KoiPlayback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 播放速度能做的操作。 */
interface SpeedActions {
    /** 改成 [speed]，1 是正常速度。 */
    fun set(speed: Float)

    /** 在选的速度上快一档（[direction] 为 1）或慢一档（-1），到头了不变。 */
    fun step(direction: Int)

    /** 按住键（[held]）时加速，松开恢复原来的速度。 */
    fun holdFast(held: Boolean)
}

/**
 * 播放速度。跟着一起看的组（[following]）时固定为 1，想改时调用 [onLocked]。
 *
 * 面板里每次调 0.1 倍。音频直通时，1 倍和别的速度之间要换一次解码方式，声音会停顿：从 1.1 调到 0.9 中途经过 1 倍，
 * 不能停顿两次。所以要跨过 1 倍时，按键停下来 [SETTLE_MS] 后播放器才换；这期间界面先写选的速度。
 */
internal class SpeedControl(
    private val stage: PlayerStage,
    private val scope: CoroutineScope,
    private val following: () -> Boolean,
    private val onLocked: () -> Unit,
    /** 正在用的播放器改成这个速度。 */
    private val play: (Float) -> Unit = { stage.playback.value?.playbackSpeed = it },
) : SpeedActions {
    /** 选的速度，这次观看内一直用：自动播下一集、换画质、改由服务器转码时照样设上；退出播放页后回到 1。 */
    var chosen = 1f
        private set

    /** 播放器现在要用的速度。 */
    private var used = 1f

    private var held = false

    /** 在等按键停下来。 */
    private var settling: Job? = null

    /** 给新建的 [playback] 设上。换了播放器就不再加速，按着的键松开再按。 */
    fun applyTo(playback: KoiPlayback) {
        stopSettling()
        show(held = false)
        used = chosen
        playback.playbackSpeed = chosen
        // 这时还没开始听播放器的报告
        stage.update { it.copy(playbackSpeed = chosen) }
    }

    /** 开始跟着一起看的组：大家都按正常速度播。 */
    fun reset() {
        stopSettling()
        chosen = 1f
    }

    /** 播放器报告实际的速度：音轨只能直通时会改回 1，界面按它写。还在等按键停下来时，报告的是之前的，不算。 */
    fun onReported(speed: Float) {
        if (settling == null) stage.update { it.copy(playbackSpeed = speed) }
    }

    override fun set(speed: Float) {
        if (following()) return onLocked()
        stopSettling()
        chosen = speed
        stage.update { it.copy(playbackSpeed = speed) }
        if ((speed == 1f) == (used == 1f)) return use(speed)
        settling = scope.launch {
            delay(SETTLE_MS)
            settling = null
            use(speed)
        }
    }

    // 不从界面上写的速度算：连着按时播放器的报告晚到，界面会退回之前的速度一下，那样就漏掉一档
    override fun step(direction: Int) {
        val next = PlaybackSpeeds.stepped(chosen, direction)
        if (next != chosen) set(next)
    }

    override fun holdFast(held: Boolean) {
        if (held == this.held) return
        if (held && following()) return onLocked()
        stopSettling()
        show(held)
        use(if (held) maxOf(HELD_SPEED, chosen) else chosen)
    }

    private fun use(speed: Float) {
        used = speed
        play(speed)
    }

    private fun stopSettling() {
        settling?.cancel()
        settling = null
    }

    private fun show(held: Boolean) {
        this.held = held
        // 选的速度本来就不比它慢时没有加速，不提示
        stage.update { it.copy(fastWhileHeld = held && chosen < HELD_SPEED) }
    }

    companion object {
        /** 按住键时的速度；本来就更快时不变。 */
        const val HELD_SPEED = 2f

        /** 比按住键后系统开始连发（一般 400 到 500 毫秒）要久。 */
        const val SETTLE_MS = 600L
    }
}
