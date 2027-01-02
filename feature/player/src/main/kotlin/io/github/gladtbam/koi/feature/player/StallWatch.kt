package io.github.gladtbam.koi.feature.player

import android.os.SystemClock
import io.github.gladtbam.koi.core.model.ServerVideo
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.player.engine.BufferingState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** 播放为什么卡着：需要多快 [needed]，实际收到多快 [actual]，到服务器的网速 [network]。都是每秒比特，不知道时为 null。 */
data class Stall(val cause: StallCause, val needed: Long?, val actual: Long, val network: Long?) {
    /** 电视这边一共收到多快：量网速时影片也在下，两样要加起来。 */
    val received: Long get() = actual + (network ?: 0)

    /** 可能是电视这边网络的问题。 */
    val maybeNetwork: Boolean get() = cause == StallCause.NETWORK || cause == StallCause.UNKNOWN

    companion object {
        /** 量网速时影片也在下，量到的仍然有影片收到的这么多倍，就说明线路没有占满。 */
        private const val SPARE_NETWORK = 2

        /**
         * 找出原因。收到的已经够快时返回 null：可能是这一段的码率特别高，不好说。
         * [transcoding]：放的是服务器正在重新编码的，不是现成的画面。
         */
        fun judge(needed: Long?, actual: Long, network: Long?, transcoding: Boolean): Stall? {
            if (needed != null && actual >= needed) return null
            val spare = network != null && when {
                // 影片下着的时候还能有这么快，放这部片子就够了
                needed != null && network >= needed -> true
                else -> network >= actual * SPARE_NETWORK && (needed == null || network + actual >= needed)
            }
            val cause = when {
                spare -> if (transcoding) StallCause.TRANSCODER else StallCause.SERVER
                // 不知道需要多少，又看不出网络有富余，就什么都说不准
                needed == null -> return null
                network == null -> StallCause.UNKNOWN
                else -> StallCause.NETWORK
            }
            return Stall(cause, needed, actual, network)
        }
    }
}

enum class StallCause {
    /** 网络没问题，服务器给文件给得慢：硬盘忙，或者媒体放在网盘上。换低画质也没有用。 */
    SERVER,

    /** 网络没问题，服务器转码跟不上播放。 */
    TRANSCODER,

    /** 网速不够。 */
    NETWORK,

    /** 收得慢，但没量出网速。 */
    UNKNOWN,
}

/**
 * 播放卡在缓冲上太久时找出原因，写在缓冲的提示里（[PlayerUiState.Ready.stall]）：同时用服务器的测速接口量一次网速，
 * 网速够而影片收得慢，就是服务器那边慢。只读测速用的随机数据，不额外读影片。只在主线程上用。
 */
internal class StallWatch(
    private val stage: PlayerStage,
    private val scope: CoroutineScope,
    /** 现在到服务器的网速，量不出来时为 null；`parallel` 时是几个连接加起来的。 */
    private val measureNetwork: suspend (session: Session, parallel: Boolean) -> Long?,
    /** 播放器缓冲到哪一步了；没在缓冲，或者断网了正在重连时为 null。 */
    private val buffering: () -> BufferingState? = {
        stage.playback.value?.takeUnless { it.reconnecting.value }?.buffering()
    },
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    /** 找到的原因，[stall] 为 null 时是没看出来。 */
    private class Finding(val stall: Stall?, val atMillis: Long)

    private var finding: Finding? = null

    /** 最近几次是什么时候播着播着卡住的。 */
    private val recent = ArrayDeque<Long>()

    /** 正在量网速：这时连接比平时多，被服务器拒绝了也不能说明平时不许用几个连接。 */
    var isMeasuring = false
        private set

    fun start() {
        scope.launch {
            // 换了播放器：换了一集、换了画质，之前的原因不算了
            stage.playback.collect {
                recent.clear()
                finding = null
                stage.update { it.copy(stall = null) }
            }
        }
        scope.launch {
            var wasBuffering = false
            stage.ui.map { it as? PlayerUiState.Ready }
                .map { Pair(it?.isBuffering == true, it?.wantsToPlay == true && it.error == null) }
                .distinctUntilChanged()
                .collectLatest { (isBuffering, isWanted) ->
                    // 开始播、跳转、暂停后继续都不算
                    if (isBuffering && !wasBuffering && buffering()?.rebuffering == true) recent += now()
                    wasBuffering = isBuffering
                    if (!isBuffering) stage.update { it.copy(stall = null) }
                    if (isBuffering && isWanted) onStalled()
                }
        }
    }

    private suspend fun onStalled() {
        recent.removeAll { now() - it > RECENT_MS }
        // 一会儿就卡一下的，每次都不久，也要说
        delay(if (recent.size >= OFTEN) OFTEN_WAIT_MS else WAIT_MS)
        val playing = stage.playing ?: return
        val known = finding?.takeIf { now() - it.atMillis < VALID_MS }
        val stall = if (known != null) {
            known.stall
        } else {
            val found = findReason(playing)
            // 断网了：找原因时收不到影片，看不出什么
            if (buffering() == null) return
            finding = Finding(found, now())
            found
        }
        stage.update { it.copy(stall = stall) }
    }

    private suspend fun findReason(playing: PlayingItem): Stall? {
        if (buffering() == null || isFastEnough()) return null
        isMeasuring = true
        try {
            val single = measureNetwork(playing.session, false)
            val stall = judge(single)
            // 影片用几个连接读，一个连接又看不出网络有没有富余时，再同时用几个连接量
            val readsInParallel = !stage.isServerStream && playing.parallelLoading
            if (single == null || !readsInParallel || stall?.cause == StallCause.SERVER) return stall
            return judge(maxOf(single, measureNetwork(playing.session, true) ?: 0))
        } finally {
            isMeasuring = false
        }
    }

    /** 影片这次缓冲以来平均收到多快。 */
    private fun receiving(): Long? = buffering()?.let { it.averageBytesPerSecond * Byte.SIZE_BITS }

    private fun isFastEnough(): Boolean {
        val needed = stage.ready?.let(::needed) ?: return false
        return (receiving() ?: 0) >= needed
    }

    private fun judge(network: Long?): Stall? {
        val state = stage.ready ?: return null
        val transcoding = when (stage.source?.serverVideo) {
            // 画面原样复制时，慢的是读文件
            null, ServerVideo.COPIED -> false
            ServerVideo.H264, ServerVideo.HEVC -> true
        }
        return receiving()?.let { Stall.judge(needed(state), it, network, transcoding) }
    }

    /** 按现在的速度放，每秒要收到多少；服务器重新编码又没限制码率时说不准。 */
    private fun needed(state: PlayerUiState.Ready): Long? {
        val bitrate = when (stage.source?.serverVideo) {
            null, ServerVideo.COPIED -> stage.playing?.version?.bitrate
            ServerVideo.H264, ServerVideo.HEVC -> state.quality.maxBitrate
        }
        return bitrate?.let { (it * state.playbackSpeed).toLong() }
    }

    internal companion object {
        /** 卡了这么久还没好就去找原因。网络正常时跳转只要两三秒。 */
        const val WAIT_MS = 10_000L

        /** [RECENT_MS] 里卡了 [OFTEN] 次的，只等这么久。 */
        const val OFTEN_WAIT_MS = 3_000L
        const val OFTEN = 3
        const val RECENT_MS = 120_000L

        /** 找过原因以后，这么久以内再卡住时直接用上次的，没看出来的也不再找。 */
        const val VALID_MS = 180_000L
    }
}
