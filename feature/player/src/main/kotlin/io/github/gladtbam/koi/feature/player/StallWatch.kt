package io.github.gladtbam.koi.feature.player

import android.os.SystemClock
import io.github.gladtbam.koi.core.model.ServerVideo
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** 播放为什么卡着：需要多快 [needed]，实际收到多快 [actual]，到服务器的网速 [network]。都是每秒比特，不知道时为 null。 */
data class Stall(val cause: StallCause, val needed: Long?, val actual: Long, val network: Long?) {
    companion object {
        /** 有别的下载同时在跑，量到的网速仍然有实际收到的这么多倍，就说明网络没有占满。 */
        private const val SPARE_NETWORK = 2

        /**
         * 找出原因。收到的已经够快时返回 null：可能是这一段的码率特别高，不好说。
         * [transcoding]：放的是服务器正在转的，不是现成的文件。
         */
        fun judge(needed: Long?, actual: Long, network: Long?, transcoding: Boolean): Stall? {
            if (needed != null && actual >= needed) return null
            val spare = network != null && network >= actual * SPARE_NETWORK &&
                (needed == null || network + actual >= needed)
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
    /** 现在到服务器的网速，量不出来时为 null。 */
    private val measureNetwork: suspend (Session) -> Long?,
    /** 播放器这次开始缓冲以来平均收到多快；没在缓冲，或者断网了正在重连时为 null。 */
    private val receiving: () -> Long? = {
        val playback = stage.playback.value?.takeUnless { it.reconnecting.value }
        playback?.buffering()?.let { it.averageBytesPerSecond * Byte.SIZE_BITS }
    },
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    /** 最近几次是什么时候开始卡的。 */
    private val recent = ArrayDeque<Long>()
    private var judgedAt = 0L

    fun start() {
        scope.launch {
            // 换了播放器：换了一集、换了画质，之前的原因不算了
            stage.playback.collect {
                recent.clear()
                stage.update { it.copy(stall = null) }
            }
        }
        scope.launch {
            stage.ui.map { it is PlayerUiState.Ready && it.isBuffering && it.wantsToPlay && it.error == null }
                .distinctUntilChanged()
                .collectLatest { if (it) onStalled() }
        }
    }

    private suspend fun onStalled() {
        val began = now()
        recent.removeAll { began - it > RECENT_MS }
        recent += began
        // 一会儿就卡一下的，每次都不久，也要说
        delay(if (recent.size >= OFTEN) OFTEN_WAIT_MS else WAIT_MS)
        if (stage.ready?.stall != null && now() - judgedAt < VALID_MS) return
        val playing = stage.playing ?: return
        if (receiving() == null) return
        val network = measureNetwork(playing.session)
        val actual = receiving() ?: return
        judgedAt = now()
        stage.update {
            it.copy(stall = Stall.judge(needed(it), actual, network, transcoding = stage.isServerStream))
        }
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

        /** 找到的原因这么久以后再卡住时重新找，之前直接用上次的。 */
        const val VALID_MS = 180_000L
    }
}
