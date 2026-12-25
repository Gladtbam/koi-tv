package io.github.gladtbam.koi.feature.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 逐帧看。同一时间只走一步：按住不放时按键比画面快得多，上一步还没走完的都不算，松开就停，不会攒下一串接着走。
 * 一下一下按的不能丢：后退一帧要重新解码，慢一些，按得快时记下来接着走，最多记 [MAX_WAITING] 下。
 */
internal class FrameSteps(
    private val scope: CoroutineScope,
    /** 走一帧，走完或者走不了才返回。 */
    private val step: suspend (forward: Boolean) -> Unit,
    /** 让播放器跟到画面上这一帧。 */
    private val sync: () -> Unit,
) {
    /** 正在逐帧看。这时的跳转只是为了显示那一帧，不用每一步都告诉服务器。 */
    var active = false
        private set

    private var job: Job? = null
    private val waiting = ArrayDeque<Boolean>()

    fun open() {
        active = true
    }

    /** 走一帧。[held] 表示是按住不放时系统重复发来的。 */
    fun step(forward: Boolean, held: Boolean = false) {
        if (!active) return
        if (job?.isActive == true) {
            if (!held && waiting.size < MAX_WAITING) waiting += forward
            return
        }
        job = scope.launch {
            step.invoke(forward)
            while (true) step.invoke(waiting.removeFirstOrNull() ?: break)
        }
    }

    /** 返回刚才是不是在逐帧看。 */
    fun close(): Boolean {
        if (!active) return false
        stop()
        sync()
        active = false
        return true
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
