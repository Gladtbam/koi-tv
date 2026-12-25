package io.github.gladtbam.koi.feature.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * 一次播放的开始和进度按顺序报告：上一条有了结果才发下一条，等着的只留最新的。
 *
 * 服务器按收到的先后改播放位置。断网时卡住的旧进度要是在“播放结束”之后才送到，位置就被改回旧的，
 * Emby 上不到片长的 5% 时直接清零。所以结束时先用 [finish] 拿到还没发完的那条，等它有了结果再报告结束。
 *
 * 只在主线程上用。[scope] 要比播放页活得久，退出播放页时正在发的才发得完。
 */
internal class ProgressReports(private val scope: CoroutineScope) {
    private var waiting: Channel<suspend () -> Unit>? = null
    private var sending: Job? = null

    /** 第一条（开始播放）总是会发。 */
    fun send(report: suspend () -> Unit) {
        waiting?.let {
            it.trySend(report)
            return
        }
        val next = Channel<suspend () -> Unit>(Channel.CONFLATED)
        waiting = next
        sending = scope.launch {
            report()
            for (later in next) later()
        }
    }

    /** 这次播放结束了：还等着的不发了，返回正在发的那条；下一次 [send] 是新的一次播放。 */
    fun finish(): Job? {
        waiting?.cancel()
        waiting = null
        return sending.also { sending = null }
    }
}
