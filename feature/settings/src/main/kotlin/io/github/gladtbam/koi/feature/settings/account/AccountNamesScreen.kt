package io.github.gladtbam.koi.feature.settings.account

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.AccountAvatar
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.RenameDialog
import io.github.gladtbam.koi.feature.settings.SettingsListPage

/** 设置里的“账号名称和顺序”：按下一个账号，从右侧选改名或上下移动；面板不收起，可以连续移动。 */
@Composable
fun AccountNamesScreen(modifier: Modifier = Modifier, viewModel: AccountNamesViewModel = hiltViewModel()) {
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    AccountNamesContent(accounts, viewModel::rename, viewModel::restore, viewModel::move, modifier)
}

@Composable
internal fun AccountNamesContent(
    accounts: List<NamedAccount>,
    onRename: (key: String, name: String) -> Unit,
    onRestore: (key: String) -> Unit,
    onMove: (key: String, offset: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, accounts.isNotEmpty())
    var editing by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<NamedAccount?>(null) }
    SettingsListPage(
        title = stringResource(R.string.account_names_title),
        intro = stringResource(R.string.account_names_intro),
        focusMemory = focusMemory,
        modifier = modifier,
    ) {
        items(accounts, key = { it.key }) { account ->
            ActionListItem(
                onClick = { editing = account.key },
                modifier = Modifier.restorableFocus(
                    focusMemory,
                    key = account.key,
                    isDefault = account == accounts.first(),
                ),
                leadingContent = { AccountAvatar(userName = account.name, image = account.avatar, size = 32.dp) },
                headlineContent = { Text(account.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Text(
                        text = joinWithDot(
                            listOfNotNull(account.userName.takeIf { account.renamed }, account.serverName),
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
    val index = accounts.indexOfFirst { it.key == editing }
    if (index >= 0) {
        val account = accounts[index]
        ChoicePanel(
            title = account.name,
            options = account.actions(accounts.size),
            isSelected = { false },
            label = { stringResource(it.label()) },
            onSelect = {
                when (it) {
                    AccountNameAction.RENAME -> {
                        editing = null
                        renaming = account
                    }
                    AccountNameAction.RESTORE -> {
                        editing = null
                        onRestore(account.key)
                    }
                    AccountNameAction.MOVE_UP -> onMove(account.key, -1)
                    AccountNameAction.MOVE_DOWN -> onMove(account.key, 1)
                }
            },
            onDismiss = { editing = null },
            description = stringResource(R.string.home_layout_position, index + 1, accounts.size),
            closeOnSelect = false,
            dimBehind = false,
            showSelection = false,
        )
    }
    renaming?.let { account ->
        RenameDialog(
            name = account.name,
            placeholder = account.userName,
            onSave = {
                onRename(account.key, it)
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }
}

private fun AccountNameAction.label(): Int = when (this) {
    AccountNameAction.RENAME -> R.string.account_names_rename
    AccountNameAction.RESTORE -> R.string.account_names_restore
    AccountNameAction.MOVE_UP -> R.string.home_layout_action_up
    AccountNameAction.MOVE_DOWN -> R.string.home_layout_action_down
}

@Preview(device = "id:tv_1080p")
@Composable
private fun AccountNamesPreview() {
    KoiTheme {
        AccountNamesContent(
            accounts = listOf(
                NamedAccount("s/1", "爸妈", "xiaoming", "家里的 NAS", avatar = null, renamed = true),
                NamedAccount("s/2", "小红", "小红", "家里的 NAS", avatar = null, renamed = false),
            ),
            onRename = { _, _ -> },
            onRestore = {},
            onMove = { _, _ -> },
        )
    }
}
