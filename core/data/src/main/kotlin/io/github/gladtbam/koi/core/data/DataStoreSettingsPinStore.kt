package io.github.gladtbam.koi.core.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** [file] 里保存的设置锁的 PIN。退出最后一个账号时由 [DataStoreSessionRepository] 去掉。 */
internal class DataStoreSettingsPinStore(private val file: SessionFile) : SettingsPinStore {

    override val hasSettingsPin: Flow<Boolean> = file.contents.map { it.settingsPin != null }

    override suspend fun setSettingsPin(pin: String?) {
        file.update { it.copy(settingsPin = pin?.let(StoredPin::of)) }
    }

    override suspend fun checkSettingsPin(pin: String): Boolean = file.read().settingsPin?.matches(pin) == true
}
