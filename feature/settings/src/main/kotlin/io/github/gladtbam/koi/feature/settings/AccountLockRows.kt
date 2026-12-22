package io.github.gladtbam.koi.feature.settings

import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.ListItem
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.ui.EnterPinDialog
import io.github.gladtbam.koi.core.ui.PIN_LENGTH
import io.github.gladtbam.koi.core.ui.PinDialog

/** 换账号、PIN 锁和启动时选账号要做的事。 */
internal class AccountLockActions(
    /** 用 PIN 换到某个账号；不对时返回 false。 */
    val onUnlock: suspend (key: String, pin: String) -> Boolean = { _, _ -> true },
    val onSetPin: (pin: String) -> Unit = {},
    /** 去掉当前账号的 PIN；不对时返回 false。 */
    val onClearPin: suspend (pin: String) -> Boolean = { true },
    val onAskOnStartChange: (Boolean) -> Unit = {},
)

/** 当前账号 [account] 的 PIN 锁。 */
@Composable
internal fun PinLockRow(account: AccountItem, actions: AccountLockActions, modifier: Modifier = Modifier) {
    var dialogOpen by remember { mutableStateOf(false) }
    ListItem(
        selected = false,
        onClick = { dialogOpen = true },
        modifier = modifier.widthIn(max = ContentMaxWidth),
        headlineContent = { Text(stringResource(R.string.settings_pin)) },
        supportingContent = { Text(stringResource(R.string.settings_pin_detail, account.userName)) },
        trailingContent = { Switch(checked = account.locked, onCheckedChange = null) },
    )
    if (!dialogOpen) return
    // 打开对话框时是哪种就是哪种，保存后账号的状态变了也不会换成另一个对话框
    val clearing = remember { account.locked }
    if (clearing) {
        EnterPinDialog(
            userName = account.userName,
            onPin = { pin -> actions.onClearPin(pin).also { if (it) dialogOpen = false } },
            onDismiss = { dialogOpen = false },
        )
    } else {
        SetPinDialog(
            userName = account.userName,
            onSet = {
                actions.onSetPin(it)
                dialogOpen = false
            },
            onDismiss = { dialogOpen = false },
        )
    }
}

/** 启动时选择账号，有多个账号时才显示。 */
@Composable
internal fun AskAccountRow(enabled: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    ListItem(
        selected = false,
        onClick = { onChange(!enabled) },
        modifier = modifier.widthIn(max = ContentMaxWidth),
        headlineContent = { Text(stringResource(R.string.settings_ask_account)) },
        supportingContent = { Text(stringResource(R.string.settings_ask_account_detail)) },
        trailingContent = { Switch(checked = enabled, onCheckedChange = null) },
    )
}

/** 设 PIN：输两遍，一样才保存；不一样就从头再来。 */
@Composable
private fun SetPinDialog(userName: String, onSet: (String) -> Unit, onDismiss: () -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    PinDialog(
        title = if (first == null) stringResource(R.string.settings_pin_new, userName) else stringResource(R.string.settings_pin_repeat),
        detail = stringResource(R.string.settings_pin_forgot),
        errorText = stringResource(R.string.settings_pin_mismatch),
        length = PIN_LENGTH,
        onPin = { pin ->
            when (first) {
                null -> {
                    first = pin
                    true
                }
                pin -> {
                    onSet(pin)
                    true
                }
                else -> {
                    first = null
                    false
                }
            }
        },
        onDismiss = onDismiss,
    )
}
