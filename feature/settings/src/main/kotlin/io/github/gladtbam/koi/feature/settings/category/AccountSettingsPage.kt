package io.github.gladtbam.koi.feature.settings.category

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.ui.EnterPinDialog
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.feature.settings.AccountItem
import io.github.gladtbam.koi.feature.settings.AccountLockActions
import io.github.gladtbam.koi.feature.settings.AskAccountRow
import io.github.gladtbam.koi.feature.settings.PinLockRow
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import io.github.gladtbam.koi.feature.settings.SettingsLockRow
import io.github.gladtbam.koi.feature.settings.SettingsViewModel
import io.github.gladtbam.koi.feature.settings.account.DeviceNameRow
import io.github.gladtbam.koi.feature.settings.quickconnect.QuickConnectApprovalDialogs
import io.github.gladtbam.koi.feature.settings.quickconnect.QuickConnectApprovalViewModel
import io.github.gladtbam.koi.feature.settings.server.EncryptedDnsViewModel
import io.github.gladtbam.koi.feature.settings.server.LibraryScanRow
import io.github.gladtbam.koi.feature.settings.sync.ChooseSettingsDialog
import io.github.gladtbam.koi.feature.settings.sync.ClearSyncedSettingsRow
import io.github.gladtbam.koi.feature.settings.sync.SettingsSyncRow
import io.github.gladtbam.koi.feature.settings.sync.SettingsSyncViewModel
import io.github.gladtbam.koi.feature.settings.sync.SyncStep

/** “账号”：切换、添加和退出账号，PIN 锁和设置锁，电视的名称，服务器地址、多连接加载，几台电视之间同步设置，批准别的设备的快速连接，管理员还能扫描媒体库。 */
@Composable
internal fun AccountSettingsPage(
    viewModel: SettingsViewModel,
    focusMemory: FocusMemory,
    onOpen: (SettingsDestination) -> Unit,
    modifier: Modifier = Modifier,
    quickConnect: QuickConnectApprovalViewModel = hiltViewModel(),
    settingsSync: SettingsSyncViewModel = hiltViewModel(),
    encryptedDns: EncryptedDnsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val syncState by settingsSync.uiState.collectAsStateWithLifecycle()
    val dns by encryptedDns.address.collectAsStateWithLifecycle()
    val lockActions = remember(viewModel) {
        AccountLockActions(
            onUnlock = viewModel::unlock,
            onSetPin = viewModel::setPin,
            onClearPin = viewModel::clearPin,
            onAskOnStartChange = viewModel::setAskAccountOnStart,
        )
    }
    val localNetworkBlocked by viewModel.localNetworkBlocked.collectAsStateWithLifecycle()
    // 允许以后这一行留到离开页面，焦点还在它上面
    var localNetworkShown by rememberSaveable { mutableStateOf(false) }
    if (localNetworkBlocked) localNetworkShown = true
    val quickConnectAvailable by quickConnect.available.collectAsStateWithLifecycle()
    var unlocking by remember { mutableStateOf<AccountItem?>(null) }
    // 第一次进来焦点在当前账号上；从添加账号返回时回到原来的按钮
    SettingsPage(
        title = stringResource(R.string.settings_accounts),
        focusMemory = focusMemory,
        modifier = modifier,
        focusKey = uiState.activeAccount?.key,
        // 从搜索设置来的：那一行要问过服务器才有
        rowPending = focusMemory.restoreKey == "quickConnect" && quickConnectAvailable == null,
        defaultRow = uiState.accounts.indexOfFirst { it.isActive }.coerceAtLeast(0),
    ) {
        items(uiState.accounts, key = { it.key }) { account ->
            AccountRow(
                account = account,
                onClick = {
                    when {
                        account.isActive -> Unit
                        account.locked -> unlocking = account
                        else -> viewModel.switchTo(account.key)
                    }
                },
                modifier = Modifier.settingRow(focusMemory, account.key, isDefault = account.isActive),
            )
        }
        item {
            AccountActions(
                focusMemory = focusMemory,
                signingOut = uiState.signingOut,
                canSignOut = uiState.activeAccount != null,
                onAddAccount = { onOpen(SettingsDestination.ADD_ACCOUNT) },
                onSignOut = viewModel::signOut,
            )
        }
        uiState.activeAccount?.let { account ->
            item {
                PinLockRow(
                    account = account,
                    actions = lockActions,
                    modifier = Modifier.padding(top = 8.dp).restorableFocus(focusMemory, key = "pin"),
                )
            }
            item { SettingsLockRow(modifier = Modifier.restorableFocus(focusMemory, key = "settingsLock")) }
        }
        if (uiState.accounts.size > 1) {
            item {
                AskAccountRow(
                    enabled = uiState.askAccountOnStart,
                    onChange = lockActions.onAskOnStartChange,
                    modifier = Modifier.restorableFocus(focusMemory, key = "askOnStart"),
                )
            }
        }
        if (uiState.accounts.isNotEmpty()) {
            item {
                LinkSettingRow(
                    title = stringResource(R.string.account_names_title),
                    detail = stringResource(R.string.account_names_detail),
                    onClick = { onOpen(SettingsDestination.ACCOUNT_NAMES) },
                    modifier = Modifier.settingRow(focusMemory, "accountNames"),
                )
            }
        }
        item { DeviceNameRow(modifier = Modifier.settingRow(focusMemory, "deviceName")) }
        // 只有 Android 17 及以上、又没有允许时才有
        if (localNetworkShown) {
            item {
                LinkSettingRow(
                    title = stringResource(R.string.settings_local_network),
                    detail = stringResource(
                        if (localNetworkBlocked) {
                            R.string.settings_local_network_detail
                        } else {
                            R.string.settings_local_network_allowed
                        },
                    ),
                    onClick = viewModel::allowLocalNetwork,
                    modifier = Modifier.settingRow(focusMemory, "localNetwork"),
                )
            }
        }
        uiState.activeAccount?.let { account ->
            item {
                LinkSettingRow(
                    title = stringResource(R.string.server_addresses_title),
                    detail = stringResource(R.string.settings_server_addresses_detail, account.serverName),
                    onClick = { onOpen(SettingsDestination.SERVER_ADDRESSES) },
                    modifier = Modifier.settingRow(focusMemory, "serverAddresses"),
                )
            }
            item {
                LinkSettingRow(
                    title = stringResource(R.string.server_wake_title),
                    detail = stringResource(
                        if (account.wakesServer) {
                            R.string.settings_server_wake_on
                        } else {
                            R.string.settings_server_wake_off
                        },
                        account.serverName,
                    ),
                    onClick = { onOpen(SettingsDestination.SERVER_WAKE) },
                    modifier = Modifier.settingRow(focusMemory, "serverWake"),
                )
            }
            item {
                LinkSettingRow(
                    title = stringResource(UiR.string.ui_headers_title),
                    detail = stringResource(R.string.settings_headers_detail),
                    onClick = { onOpen(SettingsDestination.CUSTOM_HEADERS) },
                    modifier = Modifier.settingRow(focusMemory, "customHeaders"),
                )
            }
            item {
                LinkSettingRow(
                    title = stringResource(UiR.string.ui_proxy_title),
                    detail = stringResource(R.string.settings_proxy_detail, account.serverName),
                    onClick = { onOpen(SettingsDestination.SERVER_PROXY) },
                    modifier = Modifier.settingRow(focusMemory, "serverProxy"),
                )
            }
            item {
                LinkSettingRow(
                    title = stringResource(R.string.settings_dns),
                    detail = dns?.let { stringResource(R.string.settings_dns_on, it.removePrefix("https://")) }
                        ?: stringResource(R.string.settings_dns_off),
                    onClick = { onOpen(SettingsDestination.ENCRYPTED_DNS) },
                    modifier = Modifier.settingRow(focusMemory, "encryptedDns"),
                )
            }
            item {
                LinkSettingRow(
                    title = stringResource(R.string.settings_connection),
                    detail = stringResource(R.string.settings_connection_detail, account.serverName),
                    onClick = { onOpen(SettingsDestination.CONNECTION) },
                    modifier = Modifier.settingRow(focusMemory, "connection"),
                )
            }
            item {
                SwitchSettingRow(
                    title = stringResource(R.string.settings_parallel_loading),
                    checked = account.parallelLoading,
                    onChange = viewModel::setParallelLoading,
                    detail = stringResource(R.string.settings_parallel_loading_detail, account.serverName),
                    modifier = Modifier.settingRow(focusMemory, "parallelLoading"),
                )
            }
            item {
                SettingsSyncRow(
                    uiState = syncState,
                    serverName = account.serverName,
                    onChange = settingsSync::setEnabled,
                    modifier = Modifier.settingRow(focusMemory, "settingsSync"),
                )
            }
            if (syncState.canClear) {
                item(key = "clearSyncedSettings") {
                    ClearSyncedSettingsRow(
                        uiState = syncState,
                        onClear = settingsSync::clearServer,
                        modifier = Modifier.settingRow(focusMemory, "clearSyncedSettings"),
                    )
                }
            }
            if (account.administrator) {
                item(key = "libraryScan") {
                    LibraryScanRow(
                        accountKey = account.key,
                        serverName = account.serverName,
                        modifier = Modifier.settingRow(focusMemory, "libraryScan"),
                    )
                }
            }
            // 要问过服务器才知道有没有，放在最后，出现时上面的行不动
            if (quickConnectAvailable == true) {
                item(key = "quickConnect") {
                    LinkSettingRow(
                        title = stringResource(R.string.settings_quick_connect),
                        detail = stringResource(R.string.settings_quick_connect_detail, account.userName),
                        onClick = quickConnect::start,
                        modifier = Modifier.settingRow(focusMemory, "quickConnect"),
                    )
                }
            }
        }
    }
    unlocking?.let { account ->
        EnterPinDialog(
            userName = account.name,
            onPin = { pin -> viewModel.unlock(account.key, pin).also { if (it == PinCheck.Right) unlocking = null } },
            onDismiss = { unlocking = null },
        )
    }
    QuickConnectApprovalDialogs(quickConnect)
    if (syncState.step == SyncStep.CHOOSING) {
        ChooseSettingsDialog(onChoose = settingsSync::choose, onDismiss = settingsSync::cancelChoosing)
    }
}
