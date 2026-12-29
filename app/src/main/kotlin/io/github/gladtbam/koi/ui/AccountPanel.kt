package io.github.gladtbam.koi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.R
import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.EnterPinDialog
import io.github.gladtbam.koi.core.ui.joinWithDot

/** 从左侧导航的账号打开：选另一个已保存的账号，有 PIN 的先输入 PIN。换过去以后应用回到它的首页，面板也就关了。 */
@Composable
fun AccountPanel(viewModel: AccountSwitchViewModel, onDismiss: () -> Unit) {
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    var unlocking by remember { mutableStateOf<SwitchableAccount?>(null) }
    val account = unlocking
    if (account != null) {
        EnterPinDialog(
            userName = account.name,
            // 进首页之前可能要等一会儿服务器，先关掉，免得像是 PIN 没输对
            onPin = { pin -> viewModel.unlock(account.key, pin).also { if (it == PinCheck.Right) onDismiss() } },
            onDismiss = { unlocking = null },
        )
        return
    }
    ChoicePanel(
        title = stringResource(R.string.nav_switch_account),
        options = accounts,
        isSelected = { it.isActive },
        label = { it.name },
        optionDetail = { option ->
            joinWithDot(
                listOfNotNull(
                    option.serverName,
                    stringResource(R.string.account_needs_pin).takeIf { option.locked && !option.isActive },
                ),
            )
        },
        onSelect = { option ->
            when {
                option.isActive -> onDismiss()
                option.locked -> unlocking = option
                else -> {
                    onDismiss()
                    viewModel.switchTo(option.key)
                }
            }
        },
        onDismiss = onDismiss,
        closeOnSelect = false,
    )
}
