package io.github.gladtbam.koi.feature.settings.search

import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsCategory

/** “账号”里能搜到的行。 */
internal fun accountEntries(): List<SettingEntry> = with(SettingsCategory.ACCOUNTS) {
    listOf(
        row("add", R.string.settings_add_account),
        row("signOut", R.string.settings_sign_out),
        row("pin", R.string.settings_pin),
        row("settingsLock", R.string.settings_lock, R.string.settings_lock_detail),
        row("askOnStart", R.string.settings_ask_account, R.string.settings_ask_account_detail, { it.severalAccounts }),
        row("accountNames", R.string.account_names_title, R.string.account_names_detail),
        row("deviceName", R.string.settings_device_name, R.string.settings_device_name_detail, words = "DLNA"),
        row(
            "localNetwork",
            R.string.settings_local_network,
            R.string.settings_local_network_detail,
            { it.localNetworkBlocked },
        ),
        row("serverAddresses", R.string.server_addresses_title),
        row("serverWake", R.string.server_wake_title),
        row("customHeaders", UiR.string.ui_headers_title, R.string.settings_headers_detail),
        row("serverProxy", UiR.string.ui_proxy_title),
        row("encryptedDns", R.string.settings_dns, R.string.settings_dns_detail, words = "DoH DNS over HTTPS"),
        row("connection", R.string.settings_connection),
        row("parallelLoading", R.string.settings_parallel_loading),
        row("settingsSync", R.string.settings_sync),
        row("libraryScan", R.string.settings_scan, null, { it.administrator }),
        row("quickConnect", R.string.settings_quick_connect, null, { it.quickConnect }),
    )
}
