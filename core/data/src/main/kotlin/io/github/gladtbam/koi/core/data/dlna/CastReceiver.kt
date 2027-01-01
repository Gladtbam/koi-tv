package io.github.gladtbam.koi.core.data.dlna

import android.content.Context
import android.os.SystemClock
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.AccountGateState
import io.github.gladtbam.koi.core.data.DeviceNameSetting
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.network.LocalNetworkState
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

/**
 * 接收手机投来的视频（DLNA）。
 *
 * 设置里打开后，Koi 在前台时才能在手机上看到这台电视：后台的应用不能自己打开播放页。正在选账号、输 PIN 时也不收，
 * 投来的视频会盖住 PIN。没登录服务器也能用，投来的视频和服务器没有关系。
 *
 * 投来视频时，应用按 [openRequests] 打开投屏的播放页；正在播服务器上的视频时，那个播放页按 [arrivals] 先停下、报告进度。
 */
@Singleton
class CastReceiver internal constructor(
    enabled: Flow<Boolean>,
    gateState: Flow<AccountGateState>,
    private val renderer: CastRenderer,
    /** 系统允许连接局域网；不允许时手机找不到电视。 */
    localNetworkAllowed: Flow<Boolean> = flowOf(true),
    /** 给电视起的名字，改了要重新广播。 */
    deviceName: Flow<String?> = flowOf(null),
    /** 充当接收端，一直到取消。 */
    private val service: suspend () -> Unit,
) {
    private constructor(
        settings: PlaybackSettingsRepository,
        gate: AccountGate,
        localNetwork: LocalNetworkAccess,
        context: Context,
        deviceName: DeviceNameSetting,
        renderer: CastRenderer,
    ) :
        this(
            settings.settings.map { it.castReceiver },
            gate.state,
            renderer,
            localNetwork.state.map { it == LocalNetworkState.ALLOWED },
            deviceName.custom,
            DlnaService(context, renderer, deviceName)::run,
        )

    @Inject
    constructor(
        @ApplicationContext context: Context,
        settings: PlaybackSettingsRepository,
        gate: AccountGate,
        localNetwork: LocalNetworkAccess,
        deviceName: DeviceNameSetting,
    ) : this(settings, gate, localNetwork, context, deviceName, CastRenderer(SystemClock::elapsedRealtime))

    private val foreground = MutableStateFlow(false)
    private val screen = MutableStateFlow<CastScreen?>(null)

    /** 投屏的播放页开着。 */
    val isPlaying: Flow<Boolean> = screen.map { it != null }.distinctUntilChanged()

    /** 有没有 Koi 的页面在显示。 */
    fun setForeground(visible: Boolean) {
        foreground.value = visible
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val wanted: Flow<Boolean> = combine(
        combine(enabled, localNetworkAllowed) { enabled, allowed -> enabled && allowed },
        gateState,
        // 切换页面时会短暂没有页面显示，不算离开
        foreground.transformLatest {
            if (!it) delay(ReadySession.AWAY_AFTER_MS)
            emit(it)
        },
    ) { enabled, gate, visible -> enabled && visible && gate != AccountGateState.Choosing }
        .distinctUntilChanged()

    /** 接不接收，以什么名字。 */
    private val wantedAs: Flow<Pair<Boolean, String?>> = wanted.combine(deviceName, ::Pair).distinctUntilChanged()

    /** 应用启动时调用。 */
    fun start(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) { receive() }
    }

    internal suspend fun receive() = wantedAs.collectLatest { (wanted, _) ->
        if (!wanted) return@collectLatest
        try {
            coroutineScope {
                val forgetting = launch { renderer.forgetWhenIdle(screen.map { it != null }) }
                service()
                forgetting.cancel()
            }
        } catch (e: IOException) {
            Log.w(TAG, "接收投屏启动失败", e)
        } finally {
            renderer.clear()
        }
    }

    private val castIds: Flow<Int?> = renderer.target.map { it?.castId }.distinctUntilChanged()

    /** 又投来了一个视频。只有开始收集以后的才算。 */
    val arrivals: Flow<Unit> = castIds.drop(1).filterNotNull().map { }

    /** 投来了视频，而投屏的播放页没开着：应用据此打开它。过一会儿还没打开（比如用户刚好离开了 Koi）就告诉手机停下了。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val openRequests: Flow<Unit> = combine(castIds, screen) { castId, screen -> castId.takeIf { screen == null } }
        .distinctUntilChanged()
        .transformLatest { castId ->
            if (castId == null) return@transformLatest
            emit(Unit)
            delay(OPEN_TIMEOUT_MS)
            renderer.left(castId)
        }

    /** 投屏的播放页打开时调用。 */
    fun attach(): CastScreen = CastScreen(renderer) { screen.compareAndSet(it, null) }.also { screen.value = it }

    private companion object {
        const val TAG = "CastReceiver"
        const val OPEN_TIMEOUT_MS = 15_000L
    }
}

/** 投屏的播放页：按 [target] 播放，把实际情况报告给手机。 */
class CastScreen internal constructor(private val renderer: CastRenderer, private val onClose: (CastScreen) -> Unit) {

    /** 该播什么；变成 null 时手机停了投屏，或者刚报告过播完、出错。 */
    val target: StateFlow<CastTarget?> = renderer.target

    /** 状态变了、跳转了时报告，见 [CastRenderer.report]。[target] 是播放页已经照着做的那一份。 */
    fun report(target: CastTarget, playback: CastPlayback) = renderer.report(target.castId, target.revision, playback)

    fun ended(target: CastTarget) = renderer.ended(target.castId)

    fun failed(target: CastTarget) = renderer.failed(target.castId)

    /** 出错后再试一次；已经不接收投屏了时返回 false。 */
    fun retry(): Boolean = try {
        renderer.play()
        true
    } catch (_: UpnpException) {
        false
    }

    /**
     * 离开播放页，[target] 是正在播的。可以多次调用。
     * 先告诉手机停下，再算作关掉：反过来的话，应用会以为还有视频没人播，又打开一次。
     */
    fun close(target: CastTarget?) {
        target?.let { renderer.left(it.castId) }
        onClose(this)
    }
}
