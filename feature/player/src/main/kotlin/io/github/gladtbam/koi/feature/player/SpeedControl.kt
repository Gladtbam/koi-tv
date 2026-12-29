package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.player.engine.KoiPlayback

/** 播放速度能做的操作。 */
interface SpeedActions {
    /** 改成 [speed]，1 是正常速度。 */
    fun set(speed: Float)

    /** 按住键（[held]）时加速，松开恢复原来的速度。 */
    fun holdFast(held: Boolean)
}

/** 播放速度。跟着一起看的组（[following]）时固定为 1，想改时调用 [onLocked]。 */
internal class SpeedControl(
    private val stage: PlayerStage,
    private val following: () -> Boolean,
    private val onLocked: () -> Unit,
    /** 正在用的播放器改成这个速度。 */
    private val play: (Float) -> Unit = { stage.playback.value?.playbackSpeed = it },
) : SpeedActions {
    /** 选的速度，这次观看内一直用：自动播下一集、换画质、改由服务器转码时照样设上；退出播放页后回到 1。 */
    var chosen = 1f
        private set

    private var held = false

    /** 给新建的 [playback] 设上。换了播放器就不再加速，按着的键松开再按。 */
    fun applyTo(playback: KoiPlayback) {
        show(held = false)
        playback.playbackSpeed = chosen
    }

    /** 开始跟着一起看的组：大家都按正常速度播。 */
    fun reset() {
        chosen = 1f
    }

    override fun set(speed: Float) {
        if (following()) return onLocked()
        chosen = speed
        play(speed)
        stage.update { it.copy(playbackSpeed = speed) }
    }

    override fun holdFast(held: Boolean) {
        if (held == this.held) return
        if (held && following()) return onLocked()
        show(held)
        play(if (held) maxOf(HELD_SPEED, chosen) else chosen)
    }

    private fun show(held: Boolean) {
        this.held = held
        stage.update { it.copy(fastWhileHeld = held) }
    }

    companion object {
        /** 按住键时的速度；本来就更快时不变。 */
        const val HELD_SPEED = 2f
    }
}
