package io.github.gladtbam.koi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.AccountGateState
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.ServerAddresses
import io.github.gladtbam.koi.core.data.ServerWaker
import io.github.gladtbam.koi.core.data.StartLibrary
import io.github.gladtbam.koi.core.data.boot.NetworkAfterBoot
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.network.LocalNetworkState
import io.github.gladtbam.koi.core.data.remote.ServerDowntime
import io.github.gladtbam.koi.core.data.sync.SettingsSync
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

sealed interface AuthState {
    /** 还没读完保存的会话。 */
    data object Loading : AuthState

    data object LoggedOut : AuthState

    /** 有账号，但还没选谁在看。 */
    data object ChoosingAccount : AuthState

    /** [account] 是当前会话的 key，[startLibrary] 是进去以后先打开的媒体库，为 null 时是首页。 */
    data class LoggedIn(val account: String, val startLibrary: StartLibrary?) : AuthState
}

/** 用哪个账号登录决定显示哪组页面：登录、切换账号、退出登录都只改会话，页面跟着切换。 */
@HiltViewModel
class MainViewModel @Inject constructor(
    gate: AccountGate,
    private val addresses: ServerAddresses,
    private val waker: ServerWaker,
    private val settingsSync: SettingsSync,
    private val homeLayouts: HomeLayoutRepository,
    private val networkAfterBoot: NetworkAfterBoot,
    val localNetwork: LocalNetworkAccess,
    val downtime: ServerDowntime,
) : ViewModel() {

    private val _connecting = MutableStateFlow(false)

    /** 正在从服务器的几个地址里选能连的，等了 [CONNECTING_HINT_MS] 还没选好。 */
    val connecting: StateFlow<Boolean> = _connecting.asStateFlow()

    /** 服务器休眠了，正在唤醒它。 */
    val waking: StateFlow<Boolean> = waker.waking

    private var wakeJob: Job? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    val authState: StateFlow<AuthState> = gate.state
        .transformLatest { state ->
            if (state is AccountGateState.Entered) {
                // 开了设置同步的账号有自己的一套设置，显示页面之前换上
                settingsSync.activate(state.account)
                // 服务器有几个地址时先选好再进首页，不然首页会用上次的地址去读，在外面打开时要等到超时
                prepare(state.account)
            }
            when (state) {
                AccountGateState.SignedOut -> emit(AuthState.LoggedOut)
                AccountGateState.Choosing -> emit(AuthState.ChoosingAccount)
                // 进去以后在设置里改了打开时进入哪一页，也马上知道：接着播放上次没看完的时，按返回键回到那一页
                is AccountGateState.Entered -> emitAll(
                    homeLayouts.layout(state.account).map { AuthState.LoggedIn(state.account, it.startLibrary) },
                )
            }
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, AuthState.Loading)

    /** 不等服务器醒来，直接进首页。 */
    fun skipWaking() {
        wakeJob?.cancel()
    }

    private suspend fun prepare(account: String) = coroutineScope {
        val hint = launch {
            delay(CONNECTING_HINT_MS)
            _connecting.value = true
        }
        try {
            networkAfterBoot.await()
            localNetwork.settleFor(account)
            var waited = false
            // 没有允许连接局域网时唤醒发不出去，等也没用
            if (localNetwork.state.value == LocalNetworkState.ALLOWED) {
                val wake = launch { waited = waker.awaitServer(account) }
                wakeJob = wake
                wake.join()
            }
            // 等的时候可能刚选过一次、都连不上，醒来后要重新选
            addresses.prepare(account, recheck = waited)
        } finally {
            hint.cancel()
            _connecting.value = false
        }
    }

    private companion object {
        /** 一般很快就选好，等这么久才提示，免得闪一下。 */
        const val CONNECTING_HINT_MS = 500L
    }
}
