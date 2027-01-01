package io.github.gladtbam.koi.feature.settings.category

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.icons.KoiIcon
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.ui.AccountAvatar
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.focusLine
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.rememberTvConfirmation
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.feature.settings.AccountItem
import io.github.gladtbam.koi.feature.settings.R

/** 一个登录过的账号，按下就切换过去。 */
@Composable
internal fun AccountRow(account: AccountItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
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
internal fun AccountActions(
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
