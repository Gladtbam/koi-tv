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
 * 刚开始播放就连不上，或者服务器说文件不存在、没有权限时，和 Media3 默认的一样：缓冲没用完就接着试，
 * 画面停下来等、又试过几次还不行才报错，免得让人干等。服务器内部出错（转码时偶尔取不到某一段，再要一次就有）多试几次。
 *
 * 视频的读取用它当出错策略，也用它听连接有没有建立；[attach] 之后才知道播放器停没停下来等。
 * 出错策略在播放线程上调用，连接的回调在加载线程上，播放器的回调在主线程上。
 */
@OptIn(UnstableApi::class)
internal class NetworkRecovery(
    /** 每从网络读到一些就调用，参数是字节数。在加载线程上调用。 */
    private val onDownloaded: (Int) -> Unit = {},
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : DefaultLoadErrorHandlingPolicy(),
    TransferListener {

    @Volatile
    private var started = false

    /** 播放器没有可播的数据，正在等：刚打开，或者缓冲用完了。 */
    @Volatile
    private var starving = true

    /** 播放器从什么时候开始停下来等数据；没在等，或者用户暂停了时为 null。 */
    @Volatile
    private var stalledSince: Long? = null

    /** 各个下载任务最近一次断网时已经出错的次数。只在播放线程上用。 */
    private val lostAt = HashMap<Long, Int>()

    private val _reconnecting = MutableStateFlow(false)

    /** 连接断了、正在重试。缓冲够的时候画面还在播，界面只在停下来等时提示。 */
    val reconnecting: StateFlow<Boolean> = _reconnecting.asStateFlow()

    /** 连着卡过几次、特意多攒一些时拦着播放器的那个，见 [BufferingMeter]。 */
    @Volatile
    var hold: PlaybackHold? = null

    fun attach(player: Player, hold: PlaybackHold) {
        this.hold = hold
        player.addListener(
            object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) =
                    onPlayerState(player.playbackState, player.playWhenReady)
            },
        )
    }

    fun onPlayerState(playbackState: Int, playWhenReady: Boolean) {
        if (playbackState == Player.STATE_READY) started = true
        starving = playbackState != Player.STATE_READY
        if (started && playbackState == Player.STATE_BUFFERING && playWhenReady) {
            if (stalledSince == null) stalledSince = now()
        } else {
            stalledSince = null
        }
    }

    // 播放器攒够这么多次错误就会报错；断网时要一直试，次数由 retryDelay 控制
    override fun getMinimumLoadableRetryCount(dataType: Int): Int = Int.MAX_VALUE

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long = retryDelay(
        defaultDelay = super.getRetryDelayMsFor(loadErrorInfo),
        trouble = loadErrorInfo.exception.trouble(),
        errorCount = loadErrorInfo.errorCount,
        taskId = loadErrorInfo.loadEventInfo.loadTaskId,
    )

    override fun onLoadTaskConcluded(loadTaskId: Long) {
        lostAt.remove(loadTaskId)
    }

    /**
     * [defaultDelay] 是 Media3 默认的等待时间，[C.TIME_UNSET] 表示不该再试。[errorCount] 是下载任务 [taskId] 一共出错的次数，
     * 断网时的那些也在里面：断了很久刚连上时服务器出错，只算断网之后的几次。
     */
    fun retryDelay(defaultDelay: Long, trouble: Trouble, errorCount: Int, taskId: Long = 0): Long {
        if (defaultDelay == C.TIME_UNSET) return defaultDelay
        if (!started || trouble != Trouble.DISCONNECTED) {
            // 服务器有回应，已经连上了
            if (trouble != Trouble.DISCONNECTED) _reconnecting.value = false
            val retries = if (started && trouble == Trouble.SERVER_ERROR) {
                SERVER_ERROR_RETRIES
            } else {
                DEFAULT_MIN_LOADABLE_RETRY_COUNT
            }
            val errors = errorCount - (lostAt[taskId] ?: 0)
            // 特意多攒一些时也停着：攒好的先放，放的时候接着试，还不行再报错
            return if (starving && errors > retries && hold?.giveUp() != true) C.TIME_UNSET else defaultDelay
        }
        lostAt[taskId] = errorCount
        val waited = stalledSince?.let { now() - it } ?: 0
        val giveUp = waited >= GIVE_UP_MS
        _reconnecting.value = !giveUp
        return if (giveUp) C.TIME_UNSET else defaultDelay
    }

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (isNetwork) onConnected()
    }

    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (isNetwork) onDownloaded(bytesTransferred)
    }

    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    fun onConnected() {
        _reconnecting.value = false
    }

    /** 读取出错的几类原因，决定重试多久。 */
    enum class Trouble {
        /** 连接断了、超时，或者服务器暂时不可用。 */
        DISCONNECTED,

        /** 服务器处理这个请求时内部出错（其余 5xx）。 */
        SERVER_ERROR,
        OTHER,
    }

    companion object {
        const val GIVE_UP_MS = 3 * 60_000L

        /** 服务器内部出错时最多重试这么多次，间隔 0、1、2……5 秒，共约 20 秒。 */
        const val SERVER_ERROR_RETRIES = 7

        /** 反向代理后面的服务器正在重启时，代理先返回这些；52x 是 Cloudflare 的。 */
        private val SERVER_UNAVAILABLE = setOf(502, 503, 504) + (520..524)
        private val SERVER_ERRORS = 500..599

        /** [reason] 是 Media3 的错误码，[responseCode] 是 HTTP 状态码，没收到响应时为 null。 */
        fun trouble(reason: Int, responseCode: Int?): Trouble = when {
            responseCode in SERVER_UNAVAILABLE -> Trouble.DISCONNECTED
            responseCode != null -> if (responseCode in SERVER_ERRORS) Trouble.SERVER_ERROR else Trouble.OTHER
            reason == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                reason == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> Trouble.DISCONNECTED
            else -> Trouble.OTHER
        }

        private fun Throwable.trouble(): Trouble {
            val error = generateSequence(this) {
                it.cause
            }.filterIsInstance<DataSourceException>().firstOrNull() ?: return Trouble.OTHER
            return trouble(error.reason, (error as? HttpDataSource.InvalidResponseCodeException)?.responseCode)
        }
    }
}
