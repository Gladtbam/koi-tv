package io.github.gladtbam.koi.feature.settings.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.DeviceNameSetting
import io.github.gladtbam.koi.feature.settings.cleanName
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** [name] 是现在用的名字，[system] 是电视系统里的。 */
internal data class DeviceNameUiState(val name: String, val system: String)

/** 给这台电视起名字。 */
@HiltViewModel
class DeviceNameViewModel @Inject constructor(private val setting: DeviceNameSetting) : ViewModel() {

    internal val uiState: StateFlow<DeviceNameUiState> = setting.custom.map(::stateOf)
        .stateIn(viewModelScope, SharingStarted.Eagerly, stateOf(setting.custom.value))

    private fun stateOf(custom: String?): DeviceNameUiState {
        val system = setting.system
        return DeviceNameUiState(custom ?: system, system)
    }

    /** 清空，或者和系统里的一样，就是不另外起名字：以后系统里改了，这里跟着变。 */
    internal fun rename(name: String) {
        val cleaned = cleanName(name, MAX_LENGTH)
        setting.set(if (cleaned == setting.system) "" else cleaned)
    }

    private companion object {
        /** DLNA 的设备名最长 64 个字节左右，手机的列表里也放不下更长的。 */
        const val MAX_LENGTH = 30
    }
}
