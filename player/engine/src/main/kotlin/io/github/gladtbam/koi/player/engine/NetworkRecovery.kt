package io.github.gladtbam.koi.player.engine

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 播放中断网时一直重试，网络恢复后从断开的位置接着下载。不用换播放器：已经缓冲的画面照常播完，
 * libass 里的字幕和片源字体也都留着。画面停下来等了 [GIVE_UP_MS] 还连不上才报错。
 *
 * 只管已经播起来以后的断网；刚开始播放就连不上，或者服务器说文件不存在、没有权限时，
 * 和 Media3 默认的一样试几次就报错，免得让人干等。
 *
 * 视频的读取用它当出错策略，也用它听连接有没有建立；[attach] 之后才知道播放器停没停下来等。
 * 出错策略在加载线程上调用，播放器的回调在主线程上。
 */
@OptIn(UnstableApi::class)
internal class NetworkRecovery(
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : DefaultLoadErrorHandlingPolicy(), TransferListener {

    @Volatile
    private var started = false

    /** 播放器从什么时候开始停下来等数据；没在等，或者用户暂停了时为 null。 */
    @Volatile
    private var stalledSince: Long? = null

    private val _reconnecting = MutableStateFlow(false)

    /** 连接断了、正在重试。缓冲够的时候画面还在播，界面只在停下来等时提示。 */
    val reconnecting: StateFlow<Boolean> = _reconnecting.asStateFlow()

    fun attach(player: Player) = player.addListener(
        object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) =
                onPlayerState(player.playbackState, player.playWhenReady)
        },
    )

    fun onPlayerState(playbackState: Int, playWhenReady: Boolean) {
        if (playbackState == Player.STATE_READY) started = true
        if (started && playbackState == Player.STATE_BUFFERING && playWhenReady) {
            if (stalledSince == null) stalledSince = now()
        } else {
            stalledSince = null
        }
    }

    // 播放器攒够这么多次错误就会报错；断网时要一直试，次数由 retryDelay 控制
    override fun getMinimumLoadableRetryCount(dataType: Int): Int = Int.MAX_VALUE

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        retryDelay(super.getRetryDelayMsFor(loadErrorInfo), loadErrorInfo.exception.isConnectionLost(), loadErrorInfo.errorCount)

    /** [defaultDelay] 是 Media3 默认的等待时间，[C.TIME_UNSET] 表示不该再试。 */
    fun retryDelay(defaultDelay: Long, connectionLost: Boolean, errorCount: Int): Long {
        if (defaultDelay == C.TIME_UNSET) return defaultDelay
        if (!started || !connectionLost) return if (errorCount > DEFAULT_MIN_LOADABLE_RETRY_COUNT) C.TIME_UNSET else defaultDelay
        val waited = stalledSince?.let { now() - it } ?: 0
        val giveUp = waited >= GIVE_UP_MS
        _reconnecting.value = !giveUp
        return if (giveUp) C.TIME_UNSET else defaultDelay
    }

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (isNetwork) onConnected()
    }

    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) = Unit

    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    fun onConnected() {
        _reconnecting.value = false
    }

    companion object {
        const val GIVE_UP_MS = 3 * 60_000L

        /** 反向代理后面的服务器正在重启时，代理先返回这些；52x 是 Cloudflare 的。 */
        private val SERVER_UNAVAILABLE = setOf(502, 503, 504) + (520..524)

        /** 读取出错的原因是连接断了、超时，或者服务器暂时不可用。[responseCode] 是 HTTP 状态码，没收到响应时为 null。 */
        fun isConnectionLost(reason: Int, responseCode: Int?): Boolean = if (responseCode != null) {
            responseCode in SERVER_UNAVAILABLE
        } else {
            reason == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                reason == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
        }

        private fun Throwable.isConnectionLost(): Boolean {
            val error = generateSequence(this) { it.cause }.filterIsInstance<DataSourceException>().firstOrNull() ?: return false
            return isConnectionLost(error.reason, (error as? HttpDataSource.InvalidResponseCodeException)?.responseCode)
        }
    }
}
