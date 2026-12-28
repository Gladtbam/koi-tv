package io.github.gladtbam.koi.feature.settings

import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.ui.EnterPinDialog
import io.github.gladtbam.koi.core.ui.EnterSettingsPinDialog
import io.github.gladtbam.koi.core.ui.PIN_LENGTH
import io.github.gladtbam.koi.core.ui.PinDialog
import io.github.gladtbam.koi.core.ui.SwitchListItem

/** 换账号、PIN 锁和启动时选账号要做的事。 */
internal class AccountLockActions(
    /** 用 PIN 换到某个账号。 */
    val onUnlock: suspend (key: String, pin: String) -> PinCheck = { _, _ -> PinCheck.Right },
    val onSetPin: (pin: String) -> Unit = {},
    /** 去掉当前账号的 PIN。 */
    val onClearPin: suspend (pin: String) -> PinCheck = { PinCheck.Right },
    val onAskOnStartChange: (Boolean) -> Unit = {},
)

/** 当前账号 [account] 的 PIN 锁。 */
@Composable
internal fun PinLockRow(account: AccountItem, actions: AccountLockActions, modifier: Modifier = Modifier) {
    var dialogOpen by remember { mutableStateOf(false) }
    SwitchListItem(
        checked = account.locked,
        onClick = { dialogOpen = true },
        modifier = modifier.widthIn(max = ContentMaxWidth),
        headlineContent = { Text(stringResource(R.string.settings_pin)) },
        supportingContent = { Text(stringResource(R.string.settings_pin_detail, account.name)) },
    )
    if (!dialogOpen) return
    // 打开对话框时是哪种就是哪种，保存后账号的状态变了也不会换成另一个对话框
    val clearing = remember { account.locked }
    if (clearing) {
        EnterPinDialog(
            userName = account.name,
            onPin = { pin -> actions.onClearPin(pin).also { if (it == PinCheck.Right) dialogOpen = false } },
            onDismiss = { dialogOpen = false },
        )
    } else {
        SetPinDialog(
            title = stringResource(R.string.settings_pin_new, account.name),
            detail = stringResource(R.string.settings_pin_forgot),
            onSet = {
                actions.onSetPin(it)
                dialogOpen = false
            },
            onDismiss = { dialogOpen = false },
        )
    }
}

/** 设置锁：打开设置、添加和退出账号之前要输入 PIN，所有账号共用。 */
@Composable
internal fun SettingsLockRow(modifier: Modifier = Modifier, viewModel: SettingsLockViewModel = hiltViewModel()) {
    val enabled by viewModel.enabled.collectAsStateWithLifecycle()
    var dialogOpen by remember { mutableStateOf(false) }
    SwitchListItem(
        checked = enabled,
        onClick = { dialogOpen = true },
        modifier = modifier.widthIn(max = ContentMaxWidth),
        headlineContent = { Text(stringResource(R.string.settings_lock)) },
        supportingContent = { Text(stringResource(R.string.settings_lock_detail)) },
    )
    if (!dialogOpen) return
    val clearing = remember { enabled }
    if (clearing) {
        EnterSettingsPinDialog(
            onPin = { pin -> viewModel.clearPin(pin).also { if (it == PinCheck.Right) dialogOpen = false } },
            onDismiss = { dialogOpen = false },
        )
    } else {
        SetPinDialog(
            title = stringResource(R.string.settings_lock_new),
            detail = stringResource(R.string.settings_lock_forgot),
            onSet = {
                viewModel.setPin(it)
                dialogOpen = false
            },
            onDismiss = { dialogOpen = false },
        )
    }
}

/** 启动时选择账号，有多个账号时才显示。 */
@Composable
internal fun AskAccountRow(enabled: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    SwitchListItem(
        checked = enabled,
        onClick = { onChange(!enabled) },
        modifier = modifier.widthIn(max = ContentMaxWidth),
        headlineContent = { Text(stringResource(R.string.settings_ask_account)) },
        supportingContent = { Text(stringResource(R.string.settings_ask_account_detail)) },
    )
}

/** 设 PIN：输两遍，一样才保存；不一样就从头再来。 */
@Composable
private fun SetPinDialog(title: String, detail: String, onSet: (String) -> Unit, onDismiss: () -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    PinDialog(
        title = if (first == null) title else stringResource(R.string.settings_pin_repeat),
        detail = detail,
        errorText = stringResource(R.string.settings_pin_mismatch),
        length = PIN_LENGTH,
        onPin = { pin ->
            when (first) {
                null -> {
                    first = pin
                    PinCheck.Right
                }
                pin -> {
                    onSet(pin)
                    PinCheck.Right
                }
                else -> {
                    first = null
                    PinCheck.Wrong
                }
            }
        },
        onDismiss = onDismiss,
    )
}
