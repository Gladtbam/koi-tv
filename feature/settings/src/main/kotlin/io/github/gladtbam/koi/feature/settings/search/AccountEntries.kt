package io.github.gladtbam.koi.feature.settings.search

import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsCategory

/** “账号”里能搜到的行。 */
internal fun accountEntries() = listOf(
    SettingEntry(SettingsCategory.ACCOUNTS, "add", R.string.settings_add_account),
    SettingEntry(SettingsCategory.ACCOUNTS, "signOut", R.string.settings_sign_out),
    SettingEntry(SettingsCategory.ACCOUNTS, "pin", R.string.settings_pin),
    SettingEntry(SettingsCategory.ACCOUNTS, "settingsLock", R.string.settings_lock, R.string.settings_lock_detail),
    SettingEntry(
        SettingsCategory.ACCOUNTS,
        "askOnStart",
        R.string.settings_ask_account,
        R.string.settings_ask_account_detail,
        { it.severalAccounts },
    ),
    SettingEntry(
        SettingsCategory.ACCOUNTS,
        "accountNames",
        R.string.account_names_title,
        R.string.account_names_detail,
    ),
    SettingEntry(
        SettingsCategory.ACCOUNTS,
        "deviceName",
        R.string.settings_device_name,
        R.string.settings_device_name_detail,
        words = "DLNA",
    ),
    SettingEntry(
        SettingsCategory.ACCOUNTS,
        "localNetwork",
        R.string.settings_local_network,
        R.string.settings_local_network_detail,
        { it.localNetworkBlocked },
    ),
    SettingEntry(SettingsCategory.ACCOUNTS, "serverAddresses", R.string.server_addresses_title),
    SettingEntry(SettingsCategory.ACCOUNTS, "serverWake", R.string.server_wake_title),
    SettingEntry(
        SettingsCategory.ACCOUNTS,
        "customHeaders",
        UiR.string.ui_headers_title,
        R.string.settings_headers_detail,
    ),
    SettingEntry(SettingsCategory.ACCOUNTS, "serverProxy", UiR.string.ui_proxy_title),
    SettingEntry(
        SettingsCategory.ACCOUNTS,
        "encryptedDns",
        R.string.settings_dns,
        R.string.settings_dns_detail,
        words = "DoH DNS over HTTPS",
    ),
    SettingEntry(SettingsCategory.ACCOUNTS, "connection", R.string.settings_connection),
    SettingEntry(SettingsCategory.ACCOUNTS, "parallelLoading", R.string.settings_parallel_loading),
    SettingEntry(SettingsCategory.ACCOUNTS, "settingsSync", R.string.settings_sync),
    SettingEntry(SettingsCategory.ACCOUNTS, "libraryScan", R.string.settings_scan, null, { it.administrator }),
    SettingEntry(SettingsCategory.ACCOUNTS, "quickConnect", R.string.settings_quick_connect, null, { it.quickConnect }),
)
