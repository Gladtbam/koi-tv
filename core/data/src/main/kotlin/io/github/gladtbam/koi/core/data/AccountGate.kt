package io.github.gladtbam.koi.core.data

import android.os.SystemClock
import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 打开 Koi 时进哪里。 */
sealed interface AccountGateState {
    /** 一个账号都没有，要登录。 */
    data object SignedOut : AccountGateState

    /** 有账号，但还没选谁在看，或者要用的账号还没输入 PIN。 */
    data object Choosing : AccountGateState

    /** [account] 是当前会话的 key。 */
    data class Entered(val account: String) : AccountGateState
}

/** 账号的 PIN 锁设置。 */
data class AccountLockSettings(
    /** 设了 PIN 的会话的 key。 */
    val locked: Set<String> = emptySet(),
    /** 有多个账号时，打开 Koi 先选谁在看。 */
    val askOnStart: Boolean = true,
)

/**
 * 电视是几个人共用的：打开 Koi 时先选谁在看，有 PIN 的账号要输入 PIN 才能进。
 *
 * 会话一直保存着，谁选过、谁输过 PIN 只记在内存里，所以重新启动 Koi 或者离开很久再回来时会再问一次。
 * PIN 只在这台电视上起作用，挡的是家里人随手点进别人的账号，不是服务器上的密码。
 *
 * 登录、换账号、退出都要经过这里，不能直接改 [SessionRepository]，否则应用会停在选账号的页面。
 */
interface AccountGate {
    val state: Flow<AccountGateState>
    val settings: Flow<AccountLockSettings>

    /**
     * 登录成功：保存会话并进入。登录时已经验证过密码，这个账号原来的 PIN 一并去掉，
     * 忘记 PIN 时重新登录就行。
     */
    suspend fun signIn(session: Session)

    /** 改用已保存的会话 [key]。设了 PIN 而 [pin] 不对，或者会话已经不在了时，什么也不改。 */
    suspend fun enter(key: String, pin: String? = null): PinCheck

    /** 删除当前会话 [key]，改用 [next]；[next] 有 PIN 时先回到选账号。 */
    suspend fun leave(key: String, next: String?)

    /** 能不能显示会话 [key] 的内容：没有 PIN，或者已经输过、没有离开 Koi 太久。 */
    suspend fun isOpen(key: String): Boolean

    /** 给会话 [key] 设 PIN。 */
    suspend fun setPin(key: String, pin: String)

    /** 去掉会话 [key] 的 PIN；[pin] 不对时留着。 */
    suspend fun clearPin(key: String, pin: String): PinCheck

    suspend fun setAskOnStart(enabled: Boolean)

    /** 应用有没有页面显示着。 */
    fun setForeground(visible: Boolean)
}

/** 和会话存在一起的账号信息，一次读出来的几项总是对得上的。 */
internal data class StoredAccounts(
    val keys: List<String>,
    val activeKey: String?,
    val lock: AccountLockSettings,
) {
    val needsChoosing: Boolean
        get() = when (activeKey) {
            null -> keys.isNotEmpty()
            in lock.locked -> true
            else -> lock.askOnStart && keys.size > 1
        }
}

internal interface AccountStore {
    val accounts: Flow<StoredAccounts>
    suspend fun setPin(key: String, pin: String?)
    suspend fun checkPin(key: String, pin: String): Boolean
    suspend fun setAskOnStart(enabled: Boolean)
}

@Singleton
internal class DefaultAccountGate(
    private val sessions: SessionRepository,
    private val store: AccountStore,
    private val scope: CoroutineScope,
    private val elapsedMillis: () -> Long,
) : AccountGate {

    @Inject
    constructor(sessions: SessionRepository, store: AccountStore, @ApplicationScope scope: CoroutineScope) :
        this(sessions, store, scope, SystemClock::elapsedRealtime)

    /**
     * 现在可以显示的账号；null 表示刚启动，还没决定要不要问。
     * 换账号时先把新账号加进来、再改当前会话，旧账号留在里面：会话写完之前当前会话还是旧的，不能因此闪一下选账号的页面。
     */
    private val entered = MutableStateFlow<Set<String>?>(null)

    @Volatile
    private var leftAt: Long? = null

    private val attempts = PinAttempts(elapsedMillis)
    private val checking = Mutex()

    override val state: Flow<AccountGateState> = flow {
        if (entered.value == null) {
            val accounts = store.accounts.first()
            entered.compareAndSet(null, if (accounts.needsChoosing) emptySet() else setOfNotNull(accounts.activeKey))
        }
        emitAll(
            combine(store.accounts, entered.filterNotNull()) { accounts, entered ->
                when (accounts.activeKey) {
                    null -> if (accounts.keys.isEmpty()) AccountGateState.SignedOut else AccountGateState.Choosing
                    in entered -> AccountGateState.Entered(accounts.activeKey)
                    else -> AccountGateState.Choosing
                }
            },
        )
    }.distinctUntilChanged()

    override val settings: Flow<AccountLockSettings> = store.accounts.map { it.lock }.distinctUntilChanged()

    override suspend fun signIn(session: Session) {
        attempts.forget(session.key)
        admit(session.key)
        sessions.setActive(session)
    }

    override suspend fun enter(key: String, pin: String?): PinCheck {
        val accounts = store.accounts.first()
        if (key !in accounts.keys) return PinCheck.Wrong
        if (key in accounts.lock.locked) {
            val checked = if (pin == null) PinCheck.Wrong else check(key, pin)
            if (checked != PinCheck.Right) return checked
        }
        admit(key)
        sessions.switchTo(key)
        return PinCheck.Right
    }

    private suspend fun check(key: String, pin: String): PinCheck = checking.withLock {
        val wait = attempts.waitMillis(key)
        if (wait > 0) return PinCheck.Blocked(wait)
        if (store.checkPin(key, pin)) {
            attempts.forget(key)
            return PinCheck.Right
        }
        attempts.missed(key)
        attempts.waitMillis(key).let { if (it > 0) PinCheck.Blocked(it) else PinCheck.Wrong }
    }

    private suspend fun admit(key: String) {
        val active = store.accounts.first().activeKey
        entered.update { current -> setOfNotNull(active.takeIf { it != null && it in current.orEmpty() }, key) }
    }

    override suspend fun leave(key: String, next: String?) {
        val locked = store.accounts.first().lock.locked
        entered.value = setOfNotNull(key, next.takeUnless { it in locked })
        sessions.remove(key, next = next)
    }

    override suspend fun isOpen(key: String): Boolean =
        key !in store.accounts.first().lock.locked || (key in entered.value.orEmpty() && !isAwayTooLong())

    /** 重新上锁要等 Koi 再打开时才做；一直没回来（放着屏保）时按这个算。 */
    private fun isAwayTooLong(): Boolean = leftAt?.let { elapsedMillis() - it >= ASK_AGAIN_AFTER_MS } == true

    override suspend fun setPin(key: String, pin: String) = store.setPin(key, pin)

    override suspend fun clearPin(key: String, pin: String): PinCheck {
        val checked = check(key, pin)
        if (checked == PinCheck.Right) store.setPin(key, null)
        return checked
    }

    override suspend fun setAskOnStart(enabled: Boolean) = store.setAskOnStart(enabled)

    override fun setForeground(visible: Boolean) {
        if (!visible) {
            leftAt = elapsedMillis()
            return
        }
        val away = elapsedMillis() - (leftAt ?: return)
        leftAt = null
        if (away < ASK_AGAIN_AFTER_MS) return
        scope.launch {
            // 还没决定过的不用管，页面显示时会决定
            if (store.accounts.first().needsChoosing) entered.update { if (it == null) null else emptySet() }
        }
    }

    internal companion object {
        /** 离开 Koi 这么久再回来，当作重新打开。 */
        const val ASK_AGAIN_AFTER_MS = 30 * 60_000L
    }
}
