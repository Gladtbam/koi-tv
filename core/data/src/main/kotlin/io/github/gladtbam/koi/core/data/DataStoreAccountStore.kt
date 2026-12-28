package io.github.gladtbam.koi.core.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** [file] 里保存的账号锁：各账号的 PIN，打开 Koi 时要不要先选账号。 */
internal class DataStoreAccountStore(private val file: SessionFile) : AccountStore {

    override val accounts: Flow<StoredAccounts> = file.contents
        .map { stored ->
            val keys = stored.sessions.map { it.key }
            StoredAccounts(
                keys = keys,
                activeKey = stored.activeKey?.takeIf { it in keys },
                lock = AccountLockSettings(locked = stored.pins.keys, askOnStart = stored.askOnStart),
            )
        }
        .distinctUntilChanged()

    override suspend fun setPin(key: String, pin: String?) {
        file.update { stored ->
            when {
                pin == null -> stored.copy(pins = stored.pins - key)
                stored.sessions.none { it.key == key } -> stored
                else -> stored.copy(pins = stored.pins + (key to StoredPin.of(pin)))
            }
        }
    }

    override suspend fun checkPin(key: String, pin: String): Boolean = file.read().pins[key]?.matches(pin) == true

    override suspend fun setAskOnStart(enabled: Boolean) {
        file.update { it.copy(askOnStart = enabled) }
    }
}
