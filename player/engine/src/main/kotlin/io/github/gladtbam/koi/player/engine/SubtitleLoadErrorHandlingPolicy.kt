package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import kotlin.math.min

/**
 * 字幕下载失败时多试几次、隔得久一点。
 *
 * 服务器第一次取片子里的字幕要先读完整个视频文件，图形字幕可能要一两分钟；ASS 插件把字幕转成 .sup 也要时间。
 * 中间的反向代理常常先超时（Cloudflare 一百秒左右返回 524），服务器其实还在处理，过一会儿再请求就有了。
 * 字幕下载失败不会中断播放，只是没有字幕，所以可以慢慢试。
 */
internal class SubtitleLoadErrorHandlingPolicy : DefaultLoadErrorHandlingPolicy(MIN_RETRY_COUNT) {

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val delay = super.getRetryDelayMsFor(loadErrorInfo)
        if (delay == C.TIME_UNSET) return delay
        return min(loadErrorInfo.errorCount * RETRY_STEP_MS, MAX_RETRY_DELAY_MS)
    }

    private companion object {
        const val MIN_RETRY_COUNT = 8
        const val RETRY_STEP_MS = 3_000L
        const val MAX_RETRY_DELAY_MS = 15_000L
    }
}
