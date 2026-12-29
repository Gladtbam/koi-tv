package io.github.gladtbam.koi.player.engine

import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.Player

/**
 * 读视频该用几个连接。平时一个；下载得比播放慢、缓冲又不多了，才一个一个地加，最多 [max] 个。缓冲够了就回到一个，
 * 不一直多占服务器的连接。服务器拒绝，或者分块出错几次后，这次播放不再加。
 *
 * [update] 在主线程上调用，[wanted] 在加载线程上读，[failed] 在读分块的线程上调用。
 */
internal class ConnectionPlanner(
    private val max: Int,
    /** 内存放不放得下分块。开始分块前问，放不下就一直只用一个。 */
    private val hasMemory: () -> Boolean = { true },
) {
    @Volatile
    var wanted = 1
        private set

    private class Sample(val bufferedPosition: Long, val time: Long)

    /** 从这时起看下载得够不够快。 */
    private var since: Sample? = null

    /** 上次缓冲装满时有多少毫秒：码率很高时，装满了也只有几秒。 */
    private var fullMillis = Long.MAX_VALUE
    private var failures = 0
    private var stopped = false

    /**
     * [positionMillis] 是播放位置，[bufferedPosition] 是缓冲到哪里；[loading] 为 false 时缓冲满了，或者全读完了。
     */
    @Synchronized
    fun update(positionMillis: Long, bufferedPosition: Long, speed: Float, loading: Boolean, now: Long) {
        if (stopped) return
        val ahead = ((bufferedPosition - positionMillis) / speed).toLong()
        if (!loading || ahead >= ENOUGH_MS) {
            if (!loading && ahead > 0) fullMillis = ahead
            wanted = 1
            since = null
            return
        }
        // 不多不少时保持现在的个数
        if (ahead > minOf(LOW_MS, fullMillis / 2)) {
            since = null
            return
        }
        val start = since
        // 往回跳了，重新看
        if (start == null || bufferedPosition < start.bufferedPosition) {
            since = Sample(bufferedPosition, now)
            return
        }
        val elapsed = now - start.time
        if (elapsed < STEP_MS) return
        val keepsUp = bufferedPosition - start.bufferedPosition >= elapsed * speed * MARGIN
        if (!keepsUp && wanted < max && (wanted > 1 || hasMemory())) wanted++
        since = Sample(bufferedPosition, now)
    }

    /**
     * 有一块没读到。[refused]：服务器明确拒绝。返回这次播放是不是从此只用一个连接了。
     * 断网时几块一起出错，第一块已经改回了一个连接，后面的不再算一次。
     */
    @Synchronized
    fun failed(refused: Boolean): Boolean {
        if (wanted > 1) failures++
        wanted = 1
        since = null
        if (refused || failures >= MAX_FAILURES) stopped = true
        return stopped
    }

    companion object {
        /** 缓冲不到这么多才加。 */
        const val LOW_MS = 15_000L

        /** 缓冲有这么多就够了。 */
        const val ENOUGH_MS = 40_000L

        /** 每看这么久决定加不加一个。 */
        const val STEP_MS = 3_000L

        /** 下载至少要比播放快这么多倍，不然早晚会停下来。 */
        const val MARGIN = 1.2f
        const val MAX_FAILURES = 2
    }
}

/** 每隔一会儿把播放器的缓冲情况告诉 [planner]。在主线程上用。 */
internal class ConnectionMonitor(
    private val player: Player,
    private val planner: ConnectionPlanner,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : Runnable {
    private val handler = Handler(player.applicationLooper)

    fun start() {
        handler.postDelayed(this, INTERVAL_MS)
    }

    override fun run() {
        planner.update(
            player.currentPosition,
            player.bufferedPosition,
            player.playbackParameters.speed,
            player.isLoading,
            now(),
        )
        handler.postDelayed(this, INTERVAL_MS)
    }

    fun release() = handler.removeCallbacks(this)

    private companion object {
        const val INTERVAL_MS = 500L
    }
}
