package io.github.gladtbam.koi.player.engine

import android.os.SystemClock

/**
 * 播着播着卡住以后，攒够多长的画面才接着放。偶尔卡一下的照 Media3 的 [USUAL_MS]；[RECENT_MS] 里又卡住的，一次比一次多攒：
 * 影片收得比放得慢时总要停，停得久一点、次数少一点，比放几秒停几秒好。只在主线程上用。
 */
internal class RebufferPatience(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private val stalls = ArrayDeque<Long>()
    private var since = 0L

    /** 攒到过最多多少，最后一次变多是什么时候。 */
    private var most = 0L
    private var grewAt = 0L

    /** 这一次要攒够这么多毫秒。 */
    var neededMillis = USUAL_MS
        private set

    val isLonger: Boolean get() = neededMillis > USUAL_MS

    fun onStalled() {
        val time = now()
        stalls.removeAll { time - it > RECENT_MS }
        neededMillis = NEEDED_MS[stalls.size.coerceAtMost(NEEDED_MS.lastIndex)]
        stalls += time
        since = time
        most = 0
        grewAt = time
    }

    /**
     * 攒了 [aheadMillis]，可以接着放了：够了，等了 [MAX_WAIT_MS]，或者再等也不会更多。[isLoading] 是播放器还在往内存里读；
     * 内存占满了就不读了，[toStorage] 时后面的还在下载到存储空间里，那里满了或者下完了时为 false。
     * [reconnecting] 是连接断了在重试：攒够平时要的就先放，放完以前也许就连上了。
     */
    fun isEnough(aheadMillis: Long, isLoading: Boolean, toStorage: Boolean, reconnecting: Boolean = false): Boolean {
        val time = now()
        if (aheadMillis > most) {
            most = aheadMillis
            grewAt = time
        }
        val stuck = time - grewAt >= STUCK_MS
        return aheadMillis >= neededMillis || time - since >= MAX_WAIT_MS ||
            (!isLoading && (!toStorage || stuck)) || (reconnecting && stuck && aheadMillis >= USUAL_MS)
    }

    /** 离接着放还差多少，0 到 99。等到 [MAX_WAIT_MS] 也会接着放，所以收得很慢时按等了多久算。 */
    fun percent(aheadMillis: Long): Int {
        val waited = if (isLonger) (now() - since) * 100 / MAX_WAIT_MS else 0
        return maxOf(aheadMillis * 100 / neededMillis, waited).coerceIn(0, 99).toInt()
    }

    internal companion object {
        /** 和 `DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS` 一样。 */
        const val USUAL_MS = 2_000L

        /** 第一次、第二次、之后各次。Media3 最多缓冲 50 秒，再多也攒不到。 */
        private val NEEDED_MS = longArrayOf(USUAL_MS, 10_000L, 30_000L)
        const val RECENT_MS = 10 * 60_000L
        const val MAX_WAIT_MS = 60_000L

        /** 该变多却这么久没有变多：连接断了，等也没有用。 */
        const val STUCK_MS = 3_000L
    }
}

/**
 * 连着卡住几次时用 [hold] 拦着播放器，攒够 [patience] 要的再放。[ahead] 是攒了多少毫秒，[isLoading] 是还在往内存里读，
 * [isFilling] 是还在往存储空间里下载，[isReconnecting] 是连接断了在重试。
 */
internal class LongerRebuffer(
    private val patience: RebufferPatience,
    private val hold: PlaybackHold,
    private val ahead: () -> Long,
    private val isLoading: () -> Boolean,
    private val isFilling: () -> Boolean,
    private val isReconnecting: () -> Boolean,
) {
    /** 播着播着卡住了。要多攒一会儿时返回 true，之后隔一会儿用 [stillWaits] 看一眼。 */
    fun onStalled(): Boolean {
        patience.onStalled()
        if (!patience.isLonger) return false
        hold.isPlayable = false
        hold.isOn = true
        return true
    }

    /** 还要接着等；够了就放开，返回 false。 */
    fun stillWaits(): Boolean {
        if (!hold.isOn) return false
        val millis = ahead()
        hold.isPlayable = millis >= RebufferPatience.USUAL_MS
        if (patience.isEnough(millis, isLoading(), toStorage = isFilling(), isReconnecting())) hold.isOn = false
        return hold.isOn
    }
}

/** 先不让播放器接着放：打开时视频渲染器说自己还没准备好。主线程上打开，播放线程上读。 */
internal class PlaybackHold {
    @Volatile
    var isOn = false

    /** 已经攒够了平时接着放要的，只是还想再多攒一些。 */
    @Volatile
    var isPlayable = false

    /** 再攒也没有用了：攒够平时要的就先放，返回是不是这样。可以在别的线程上调用。 */
    fun giveUp(): Boolean = (isOn && isPlayable).also { if (it) isOn = false }
}
