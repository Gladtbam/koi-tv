package io.github.gladtbam.koi.core.testing

import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.AccountGateState
import io.github.gladtbam.koi.core.data.AccountLockSettings
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.SettingsLock
import io.github.gladtbam.koi.core.data.certificates.certificateAt
import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.model.ServerCertificate
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.model.Session
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** 和真的仓库一样能保存多个账号，规则照 DataStoreSessionRepository。 */
class FakeSessionRepository(saved: List<Session>, active: Session?) : SessionRepository {
    constructor(active: Session? = testSession) : this(listOfNotNull(active), active)

    private val state = MutableStateFlow(saved to active?.key)

    override val sessions: Flow<List<Session>> = state.map { it.first }

    override val activeSession: Flow<Session?> =
        state.map { (list, key) -> list.firstOrNull { it.key == key } }.distinctUntilChanged()

    val active: Session? get() = state.value.let { (list, key) -> list.firstOrNull { it.key == key } }
    val activeKey: String? get() = state.value.second
    val savedKeys: List<String> get() = state.value.first.map { it.key }

    override suspend fun setActive(session: Session) = state.update { (list, _) ->
        (
            if (list.none {
                    it.key == session.key
                }
            ) {
                list + session
            } else {
                list.map { if (it.key == session.key) session else it }
            }
            ) to session.key
    }

    override suspend fun move(key: String, offset: Int) = state.update { (list, active) ->
        val from = list.indexOfFirst { it.key == key }
        if (from < 0) {
            list to active
        } else {
            list.toMutableList().apply { add((from + offset).coerceIn(list.indices), removeAt(from)) } to active
        }
    }

    override suspend fun switchTo(key: String) =
        state.update { (list, active) -> list to (if (list.any { it.key == key }) key else active) }

    override suspend fun expire(session: Session) {
        val saved = state.value.first.firstOrNull { it.key == session.key }
        if (saved?.accessToken == session.accessToken) remove(session.key, next = null)
    }

    override suspend fun update(key: String, transform: (Session) -> Session) =
        state.update { (list, active) -> list.map { if (it.key == key) transform(it) else it } to active }

    override suspend fun remove(key: String, next: String?) = state.update { (list, active) ->
        val remaining = list.filterNot { it.key == key }
        val newActive = when {
            active != key -> active
            remaining.any { it.key == next } -> next
            else -> null
        }
        remaining to newActive
    }
}

/** 换账号直接改 [sessions]；[pins] 里有的账号要用对应的 PIN。 */
class FakeAccountGate(private val sessions: SessionRepository, val pins: MutableMap<String, String> = mutableMapOf()) :
    AccountGate {
    private val lock = MutableStateFlow(AccountLockSettings(locked = pins.keys.toSet()))
    override val settings: Flow<AccountLockSettings> = lock
    override val state: Flow<AccountGateState> get() = error("测试里用不到")

    /** 电视的存储空间满了。 */
    var full = false

    override suspend fun signIn(session: Session) {
        if (full) throw IOException("没有空间")
        sessions.setActive(session)
    }

    override suspend fun enter(key: String, pin: String?): PinCheck {
        if (pins[key] != null && pins[key] != pin) return PinCheck.Wrong
        sessions.switchTo(key)
        return PinCheck.Right
    }

    override suspend fun leave(key: String, next: String?) = sessions.remove(key, next)

    override suspend fun isOpen(key: String) = key !in pins

    override suspend fun setPin(key: String, pin: String) {
        pins[key] = pin
        lock.value = lock.value.copy(locked = pins.keys.toSet())
    }

    override suspend fun clearPin(key: String, pin: String): PinCheck {
        if (pins[key] != pin) return PinCheck.Wrong
        pins -= key
        lock.value = lock.value.copy(locked = pins.keys.toSet())
        return PinCheck.Right
    }

    override suspend fun setAskOnStart(enabled: Boolean) {
        lock.value = lock.value.copy(askOnStart = enabled)
    }

    override fun setForeground(visible: Boolean) = Unit
}

/** 设置锁，[pin] 为 null 时没有设。 */
class FakeSettingsLock(pin: String? = null) : SettingsLock {
    private val saved = MutableStateFlow(pin)
    private val unlocked = MutableStateFlow(false)
    override val enabled: Flow<Boolean> = saved.map { it != null }
    override val locked: Flow<Boolean> = combine(saved, unlocked) { pin, unlocked -> pin != null && !unlocked }

    override suspend fun unlock(pin: String): PinCheck {
        if (pin != saved.value) return PinCheck.Wrong
        unlocked.value = true
        return PinCheck.Right
    }

    override fun relock() {
        unlocked.value = false
    }

    override suspend fun setPin(pin: String) {
        unlocked.value = true
        saved.value = pin
    }

    override suspend fun clearPin(pin: String): PinCheck {
        if (pin != saved.value) return PinCheck.Wrong
        saved.value = null
        return PinCheck.Right
    }

    override fun setForeground(visible: Boolean) = Unit
}

/** 测试用的证书记录：[reject] 相当于连的时候没通过验证，[trusted] 是信任过的。 */
class FakeCertificates : ServerCertificates {
    override val rejected = MutableStateFlow(emptyMap<String, ServerCertificate>())
    val trusted = mutableListOf<ServerCertificate>()

    override fun rejectedAt(address: String) = certificateAt(address, rejected.value)

    override fun forgetRejected(address: String) {
        rejectedAt(address)?.let { stale -> rejected.update { it - stale.endpoint } }
    }

    override fun trust(certificate: ServerCertificate) {
        trusted += certificate
        rejected.update { it - certificate.endpoint }
    }

    fun reject(certificate: ServerCertificate) = rejected.update { it + (certificate.endpoint to certificate) }
}

fun testCertificate(endpoint: String, sha256: String = "aa") = ServerCertificate(
    endpoint,
    sha256,
    subject = "NAS",
    validFromMillis = 0,
    validUntilMillis = 1,
    replacesTrusted = false,
)
