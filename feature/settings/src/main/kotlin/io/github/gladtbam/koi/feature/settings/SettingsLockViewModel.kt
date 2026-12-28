package io.github.gladtbam.koi.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.SettingsLock
import io.github.gladtbam.koi.core.model.PinCheck
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 设置锁：设置里的开关，和进设置之前的那道门。 */
@HiltViewModel
class SettingsLockViewModel @Inject constructor(private val lock: SettingsLock) : ViewModel() {

    val enabled: StateFlow<Boolean> = lock.enabled.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** 刚启动、还没读到时为 null。 */
    val locked: StateFlow<Boolean?> = lock.locked.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    suspend fun unlock(pin: String): PinCheck = lock.unlock(pin)

    fun relock() = lock.relock()

    fun setPin(pin: String) {
        viewModelScope.launch { lock.setPin(pin) }
    }

    suspend fun clearPin(pin: String): PinCheck = lock.clearPin(pin)
}
