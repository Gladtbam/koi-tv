package io.github.gladtbam.koi.feature.player

import kotlin.reflect.KMutableProperty0

/** 第一次播放时的按键说明，由 [KeyHelpPause] 执行。 */
interface KeyHelpActions {
    /** 第一次播放时先暂停，返回 true，由播放页显示按键说明。 */
    fun open(): Boolean

    /** 看过按键说明了，接着播放。 */
    fun close()
}

/** 第一次播放时先停下来看按键说明。一起看、开着童锁时不停，留到下次播放。[seen] 是看过没有。 */
internal class KeyHelpPause(
    private val seen: KMutableProperty0<Boolean>,
    private val group: GroupControl,
    private val childLock: ChildLock,
    private val playback: PlaybackActions,
) : KeyHelpActions {
    override fun open(): Boolean {
        if (seen.get() || group.following || childLock.active.value) return false
        playback.pause()
        return true
    }

    override fun close() {
        seen.set(true)
        playback.play()
    }
}
