package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.PinCheck
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

internal interface SettingsPinStore {
    val hasSettingsPin: Flow<Boolean>
    suspend fun setSettingsPin(pin: String?)
    suspend fun checkSettingsPin(pin: String): Boolean
}

/**
 * 给设置上的锁：打开以后，进设置、添加和退出账号都要先输入 PIN，免得孩子改设置。所有账号共用一个 PIN，和各账号自己的分开。
 *
 * 输过 PIN 只记在内存里：离开设置就重新锁上（[relock]），离开 Koi、或者设置被播放页盖住很久再回来也是。
 */
@Singleton
class SettingsLock @Inject internal constructor(
    private val store: SettingsPinStore,
    @ElapsedRealtime private val elapsedMillis: () -> Long,
) {
    private val unlocked = MutableStateFlow(false)
    private val attempts = PinAttempts(elapsedMillis)

    @Volatile
    private var leftAt: Long? = null

    /** 设了 PIN。 */
    val enabled: Flow<Boolean> = store.hasSettingsPin.distinctUntilChanged()

    /** 设了 PIN，这次还没输过。 */
    val locked: Flow<Boolean> =
        combine(enabled, unlocked) { enabled, unlocked -> enabled && !unlocked }.distinctUntilChanged()

    suspend fun unlock(pin: String): PinCheck = check(pin).also { if (it == PinCheck.Right) unlocked.value = true }

    fun relock() {
        unlocked.value = false
    }

    /** 设 PIN。这时人就在设置里，不用马上再输一遍。 */
    suspend fun setPin(pin: String) {
        // 先记下再存：反过来的话会有一瞬间是锁着的，页面就退出去了
        unlocked.value = true
        store.setSettingsPin(pin)
    }

    /** 去掉 PIN；[pin] 不对时留着。 */
    suspend fun clearPin(pin: String): PinCheck {
        val checked = check(pin)
        if (checked == PinCheck.Right) store.setSettingsPin(null)
        return checked
    }

    private suspend fun check(pin: String): PinCheck = attempts.check(ATTEMPTS_KEY) { store.checkSettingsPin(pin) }

    /** 设置所在的页面有没有显示着；播放页盖在上面时没有。 */
    fun setForeground(visible: Boolean) {
        if (!visible) {
            leftAt = elapsedMillis()
            return
        }
        val away = elapsedMillis() - (leftAt ?: return)
        leftAt = null
        if (away >= DefaultAccountGate.ASK_AGAIN_AFTER_MS) relock()
    }

    private companion object {
        const val ATTEMPTS_KEY = "settings"
    }
}
