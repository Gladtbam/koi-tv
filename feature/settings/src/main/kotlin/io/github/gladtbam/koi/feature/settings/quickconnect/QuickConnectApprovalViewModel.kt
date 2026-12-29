package io.github.gladtbam.koi.feature.settings.quickconnect

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 批准别的设备的快速连接走到了哪一步。[session] 是那台设备会登录的账号。 */
sealed interface ApprovalStep {
    val session: Session

    /** 账号有 PIN，先输 PIN。 */
    data class EnterPin(override val session: Session) : ApprovalStep

    data class EnterCode(override val session: Session) : ApprovalStep

    /** 发出去之前，写明那台设备会登录哪个账号。 */
    class Confirm(override val session: Session, val code: String) : ApprovalStep

    data class Sending(override val session: Session) : ApprovalStep

    data class Approved(override val session: Session) : ApprovalStep

    /** [error] 为 null 时是没有这个代码：输错了，或者过期了。 */
    data class Failed(override val session: Session, val error: ServerError?) : ApprovalStep
}

/**
 * 设置里的“批准快速连接”：让显示着代码的另一台设备登录当前账号。
 *
 * 批准等于把账号交给那台设备，所以和去掉 PIN 锁一样，账号有 PIN 时要先输对；代码不写进日志。
 */
@HiltViewModel
class QuickConnectApprovalViewModel @Inject constructor(
    private val sessions: SessionRepository,
    private val gate: AccountGate,
    private val authenticator: ServerAuthenticator,
) : ViewModel() {

    /** 当前账号的服务器有没有开快速连接。每次打开“账号”页时问一次，问到之前是 null，问不到时当作没开；Emby 没有。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val available: StateFlow<Boolean?> = sessions.activeSession
        .distinctUntilChangedBy { session -> session?.let { it.key to it.server.baseUrl } }
        .mapLatest { session -> session != null && authenticator.isQuickConnectEnabled(session.server) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _step = MutableStateFlow<ApprovalStep?>(null)

    /** 没在批准时为 null。 */
    val step: StateFlow<ApprovalStep?> = _step.asStateFlow()

    fun start() {
        viewModelScope.launch {
            val session = sessions.activeSession.first() ?: return@launch
            val locked = session.key in gate.settings.first().locked
            _step.compareAndSet(null, if (locked) ApprovalStep.EnterPin(session) else ApprovalStep.EnterCode(session))
        }
    }

    /** [pin] 对了才到下一步。 */
    suspend fun enterPin(pin: String): PinCheck {
        val asking = _step.value as? ApprovalStep.EnterPin ?: return PinCheck.Right
        // 已经在用这个账号，再进一次什么也不改，只核对 PIN
        val checked = gate.enter(asking.session.key, pin)
        if (checked == PinCheck.Right) _step.compareAndSet(asking, ApprovalStep.EnterCode(asking.session))
        return checked
    }

    fun enterCode(code: String) =
        _step.update { if (it is ApprovalStep.EnterCode) ApprovalStep.Confirm(it.session, code) else it }

    /** 代码没输对，重新输入。 */
    fun retype() = _step.update { step ->
        val again = step is ApprovalStep.Confirm || (step is ApprovalStep.Failed && step.error == null)
        if (step != null && again) ApprovalStep.EnterCode(step.session) else step
    }

    fun approve() {
        val confirmed = _step.value as? ApprovalStep.Confirm ?: return
        val session = confirmed.session
        if (!_step.compareAndSet(confirmed, ApprovalStep.Sending(session))) return
        viewModelScope.launch {
            _step.value = when (val result = authenticator.approveQuickConnect(session, confirmed.code)) {
                is ServerResult.Success -> if (result.value) {
                    ApprovalStep.Approved(session)
                } else {
                    ApprovalStep.Failed(
                        session,
                        error = null,
                    )
                }
                is ServerResult.Failure -> if (result.error == ServerError.SESSION_EXPIRED) {
                    sessions.expire(session.key)
                    null
                } else {
                    ApprovalStep.Failed(session, result.error)
                }
            }
        }
    }

    /** 关掉。已经发出请求后要等结果。 */
    fun dismiss() = _step.update { if (it is ApprovalStep.Sending) it else null }
}
