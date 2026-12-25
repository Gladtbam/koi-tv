package io.github.gladtbam.koi.feature.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 逐帧看。同一时间只走一步：按住不放时按键比画面快得多，上一步还没走完的都不算，松开就停，不会攒下一串接着走。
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

    fun open() {
        active = true
    }

    fun step(forward: Boolean) {
        if (!active || job?.isActive == true) return
        job = scope.launch { step.invoke(forward) }
    }

    /** 返回刚才是不是在逐帧看。 */
    fun close(): Boolean {
        if (!active) return false
        job?.cancel()
        sync()
        active = false
        return true
    }

    /** 播放器换掉了，画面从头来。 */
    fun reset() {
        job?.cancel()
        active = false
    }
}
