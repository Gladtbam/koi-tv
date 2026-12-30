package io.github.gladtbam.koi.feature.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 逐帧看。同一时间只走一步：按住不放时按键比画面快得多，上一步还没走完的都不算，松开就停，不会攒下一串接着走。
 * 一下一下按的不能丢：后退一帧要重新解码，慢一些，按得快时记下来接着走，最多记 [MAX_WAITING] 下。
 */
internal class FrameSteps(private val scope: CoroutineScope, private val host: Host) : FrameStepActions {
    interface Host {
        val hasPlayer: Boolean

        /** 跟着一起看的组：组里的人要看到同一个地方，不能自己逐帧看。 */
        val inGroup: Boolean

        /** 一起看时想逐帧看，提示不能。 */
        fun onRefused()

        fun pause()

        /** 走一帧，走完或者走不了才返回。 */
        suspend fun step(forward: Boolean)

        /** 让播放器跟到画面上这一帧。 */
        fun sync()

        /** 不逐帧看了，停在了新的位置。 */
        fun onClosed()
    }

    /** 正在逐帧看。这时的跳转只是为了显示那一帧，不用每一步都告诉服务器。 */
    var active = false
        private set

    private var job: Job? = null
    private val waiting = ArrayDeque<Boolean>()

    override fun open(): Boolean {
        if (!host.hasPlayer) return false
        if (host.inGroup) {
            host.onRefused()
            return false
        }
        host.pause()
        active = true
        return true
    }

    override fun step(forward: Boolean, held: Boolean) {
        if (!active || host.inGroup) return
        if (job?.isActive == true) {
            if (!held && waiting.size < MAX_WAITING) waiting += forward
            return
        }
        job = scope.launch {
            host.step(forward)
            while (true) host.step(waiting.removeFirstOrNull() ?: break)
        }
    }

    override fun close() {
        if (!active) return
        stop()
        host.sync()
        active = false
        host.onClosed()
    }

    /** 播放器换掉了，画面从头来。 */
    fun reset() {
        stop()
        active = false
    }

    private fun stop() {
        job?.cancel()
        waiting.clear()
    }

    private companion object {
        const val MAX_WAITING = 3
    }
}
