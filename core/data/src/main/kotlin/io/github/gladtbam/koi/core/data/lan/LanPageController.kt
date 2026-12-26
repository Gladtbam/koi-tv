package io.github.gladtbam.koi.core.data.lan

import android.util.Log
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.network.LocalNetworkState
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 局域网网页的状态。 */
sealed interface LanPageState {
    data object Starting : LanPageState

    /** [urls] 为空时没连上局域网。 */
    data class Ready(val urls: List<String>) : LanPageState

    /** 端口打不开。 */
    data object Failed : LanPageState

    /** 用户没有允许 Koi 连接局域网，手机打不开这里的地址。 */
    data object NotAllowed : LanPageState

    /** 要显示的地址，还没启动好时为 null。 */
    val addresses: List<String>? get() = (this as? Ready)?.urls
}

/**
 * 电视上的页面显示时开着 [server]（[start]），离开时关掉（[stop]），不在后台一直开着端口。
 *
 * 没有允许连接局域网时先问用户。[mayAsk] 为 false 时不问：网页只是页面上附带的，用户不是为它来的。
 */
class LanPageController(
    private val server: LanServer,
    private val localNetwork: LocalNetworkAccess,
    private val scope: CoroutineScope,
    private val mayAsk: Boolean = true,
) {

    private val _state = MutableStateFlow<LanPageState>(LanPageState.Starting)
    val state: StateFlow<LanPageState> = _state.asStateFlow()

    private var job: Job? = null

    /** 页面要不要服务开着。在后台线程上启动，启动完再看一眼：启动期间页面已经不要了就关掉。 */
    @Volatile
    private var wanted = false

    /** 网络可能变（比如换了 Wi-Fi），所以每隔几秒重新读一次地址。 */
    fun start() {
        wanted = true
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            val allowed = if (mayAsk) localNetwork.request() else localNetwork.state.value == LocalNetworkState.ALLOWED
            if (!allowed) {
                _state.value = LanPageState.NotAllowed
                return@launch
            }
            try {
                server.start()
            } catch (e: IOException) {
                Log.w(TAG, "局域网服务启动失败", e)
                _state.value = LanPageState.Failed
                return@launch
            }
            if (!wanted) {
                server.stop()
                return@launch
            }
            while (isActive) {
                _state.value = LanPageState.Ready(server.urls())
                delay(ADDRESS_REFRESH_MS)
            }
        }
    }

    /** ViewModel 清除时也要调，这时 [scope] 已经取消了。 */
    fun stop() {
        wanted = false
        job?.cancel()
        job = null
        server.stop()
        _state.value = LanPageState.Starting
    }

    private companion object {
        const val TAG = "LanPageController"
        const val ADDRESS_REFRESH_MS = 5_000L
    }
}
