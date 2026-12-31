package io.github.gladtbam.koi.feature.settings.category

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.icons.KoiIcon
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.ui.AccountAvatar
import io.github.gladtbam.koi.core.ui.EnterPinDialog
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.focusLine
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.rememberTvConfirmation
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.feature.settings.AccountItem
import io.github.gladtbam.koi.feature.settings.AccountLockActions
import io.github.gladtbam.koi.feature.settings.AskAccountRow
import io.github.gladtbam.koi.feature.settings.PinLockRow
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import io.github.gladtbam.koi.feature.settings.SettingsLockRow
import io.github.gladtbam.koi.feature.settings.SettingsViewModel
import io.github.gladtbam.koi.feature.settings.quickconnect.QuickConnectApprovalDialogs
import io.github.gladtbam.koi.feature.settings.quickconnect.QuickConnectApprovalViewModel
import io.github.gladtbam.koi.feature.settings.server.EncryptedDnsViewModel
import io.github.gladtbam.koi.feature.settings.server.LibraryScanRow
import io.github.gladtbam.koi.feature.settings.sync.ChooseSettingsDialog
import io.github.gladtbam.koi.feature.settings.sync.ClearSyncedSettingsRow
import io.github.gladtbam.koi.feature.settings.sync.SettingsSyncRow
import io.github.gladtbam.koi.feature.settings.sync.SettingsSyncViewModel
import io.github.gladtbam.koi.feature.settings.sync.SyncStep

/** “账号”：切换、添加和退出账号，PIN 锁和设置锁，服务器地址、多连接加载，几台电视之间同步设置，批准别的设备的快速连接，管理员还能扫描媒体库。 */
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

@Composable
private fun AccountRow(account: AccountItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ListItem(
        selected = account.isActive,
        onClick = onClick,
        modifier = modifier,
        // 和别的行放大得一样多
        scale = ListItemDefaults.scale(focusedScale = 1.02f),
        leadingContent = { AccountAvatar(userName = account.name, image = account.avatar, size = 32.dp) },
        headlineContent = { Text(text = account.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                text = joinWithDot(
                    // 起了名字的，还看得到是服务器上的哪个用户
                    listOfNotNull(
                        account.userName.takeIf { it != account.name },
                        account.serverName,
                        account.serverAddress,
                    ),
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = when {
            account.isActive -> {
                { Text(stringResource(R.string.settings_account_current)) }
            }
            account.locked -> {
                { KoiIcon(icon = KoiIcons.Lock, contentDescription = stringResource(R.string.settings_account_locked)) }
            }
            else -> null
        },
    )
}

/**
 * 添加账号和退出当前账号。从上面的账号列表按下键先到“添加账号”，不会一下落到退出上；
 * 退出要按两次：第一次只把按钮换成确认的文字，焦点离开或过几秒后恢复原样。
 */
@Composable
private fun AccountActions(
    focusMemory: FocusMemory,
    signingOut: Boolean,
    canSignOut: Boolean,
    onAddAccount: () -> Unit,
    onSignOut: () -> Unit,
) {
    val addAccount = remember { FocusRequester() }
    val confirmation = rememberTvConfirmation()
    val confirm = if (confirmation.isAsking) stringResource(R.string.settings_sign_out_confirm) else null
    Row(
        modifier = Modifier
            .padding(top = 8.dp)
            .focusLine()
            .focusRestorer(addAccount)
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Button(
            onClick = { if (!signingOut) onAddAccount() },
            modifier = Modifier
                .focusRequester(addAccount)
                .restorableFocus(focusMemory, key = "add"),
        ) {
            Text(stringResource(R.string.settings_add_account))
        }
        Button(
            onClick = { if (!signingOut) confirmation.press(onSignOut) },
            // 正在退出时不禁用：按钮还有焦点，禁用了焦点会丢；再按不做什么
            enabled = canSignOut,
            modifier = Modifier
                .restorableFocus(focusMemory, key = "signOut")
                .onFocusChanged { if (!it.isFocused) confirmation.cancel() }
                .spokenNow(confirm),
        ) {
            Text(
                when {
                    signingOut -> stringResource(R.string.settings_signing_out)
                    else -> confirm ?: stringResource(R.string.settings_sign_out)
                },
            )
        }
    }
}
