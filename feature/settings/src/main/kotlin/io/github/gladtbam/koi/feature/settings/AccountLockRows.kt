package io.github.gladtbam.koi.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.ui.EnterPinDialog
import io.github.gladtbam.koi.core.ui.PinDialog
import io.github.gladtbam.koi.feature.settings.category.SwitchSettingRow

/** 当前账号 [account] 的 PIN 锁。 */
@Composable
internal fun PinLockRow(
    account: AccountItem,
    onSet: (pin: String) -> Unit,
    onClear: suspend (pin: String) -> PinCheck,
    modifier: Modifier = Modifier,
) = LockRow(
    title = stringResource(R.string.settings_pin),
    detail = stringResource(R.string.settings_pin_detail, account.name),
    locked = account.locked,
    userName = account.name,
    newPin = stringResource(R.string.settings_pin_new, account.name) to stringResource(R.string.settings_pin_forgot),
    onSet = onSet,
    onClear = onClear,
    modifier = modifier,
)

/** 设置锁：打开设置、添加和退出账号之前要输入 PIN，所有账号共用。 */
@Composable
internal fun SettingsLockRow(modifier: Modifier = Modifier, viewModel: SettingsLockViewModel = hiltViewModel()) {
    val enabled by viewModel.enabled.collectAsStateWithLifecycle()
    LockRow(
        title = stringResource(R.string.settings_lock),
        detail = stringResource(R.string.settings_lock_detail),
        locked = enabled,
        userName = null,
        newPin = stringResource(R.string.settings_lock_new) to stringResource(R.string.settings_lock_forgot),
        onSet = viewModel::setPin,
        onClear = viewModel::clearPin,
        modifier = modifier,
    )
}

/** 一把锁：没上锁时设 PIN，[newPin] 是那时对话框的标题和说明；上了锁时输对 PIN 才去掉，[userName] 见 [EnterPinDialog]。 */
@Composable
private fun LockRow(
    title: String,
    detail: String,
    locked: Boolean,
    userName: String?,
    newPin: Pair<String, String>,
    onSet: (pin: String) -> Unit,
    onClear: suspend (pin: String) -> PinCheck,
    modifier: Modifier,
) {
    var dialogOpen by remember { mutableStateOf(false) }
    SwitchSettingRow(title, locked, onChange = { dialogOpen = true }, modifier, detail)
    if (!dialogOpen) return
    // 打开对话框时是哪种就是哪种，保存后状态变了也不会换成另一个对话框
    val clearing = remember { locked }
    if (clearing) {
        EnterPinDialog(
            userName = userName,
            onPin = { pin -> onClear(pin).also { if (it == PinCheck.Right) dialogOpen = false } },
            onDismiss = { dialogOpen = false },
        )
    } else {
        SetPinDialog(
            title = newPin.first,
            detail = newPin.second,
            onSet = {
                onSet(it)
                dialogOpen = false
            },
            onDismiss = { dialogOpen = false },
        )
    }
}

/** 设 PIN：输两遍，一样才保存；不一样就从头再来。 */
@Composable
private fun SetPinDialog(title: String, detail: String, onSet: (String) -> Unit, onDismiss: () -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    PinDialog(
        title = if (first == null) title else stringResource(R.string.settings_pin_repeat),
        detail = detail,
        errorText = stringResource(R.string.settings_pin_mismatch),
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
