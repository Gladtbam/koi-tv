package io.github.gladtbam.koi.feature.login

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.icons.KoiIcon
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.ui.AccountAvatar
import io.github.gladtbam.koi.core.ui.EnterPinDialog
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.tryRequestFocus

/** 打开 Koi 时选谁在看；有 PIN 的账号选中后输入 PIN。 */
@Composable
fun AccountChooserScreen(
    onAddAccount: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AccountChooserViewModel = hiltViewModel(),
) {
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val settingsLocked by viewModel.settingsLocked.collectAsStateWithLifecycle()
    var unlocking by remember { mutableStateOf<ChooserAccount?>(null) }
    AccountChooserContent(
        accounts = accounts.orEmpty(),
        onChoose = { if (it.locked) unlocking = it else viewModel.enter(it.key) },
        onAddAccount = onAddAccount,
        settingsLocked = settingsLocked,
        modifier = modifier,
    )
    unlocking?.let { account ->
        EnterPinDialog(
            userName = account.name,
            onPin = { pin -> viewModel.enter(account.key, pin).also { if (it == PinCheck.Right) unlocking = null } },
            onDismiss = { unlocking = null },
        )
    }
}

@Composable
internal fun AccountChooserContent(
    accounts: List<ChooserAccount>,
    onChoose: (ChooserAccount) -> Unit,
    onAddAccount: () -> Unit,
    modifier: Modifier = Modifier,
    settingsLocked: Boolean = false,
) {
    val initialFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val initialKey = (accounts.firstOrNull { it.lastUsed } ?: accounts.firstOrNull())?.key
    // 到点切换主题时页面重新挂上去，焦点会丢
    LaunchedEffect(initialKey != null, KoiTheme.style) {
        if (initialKey == null) return@LaunchedEffect
        withFrameNanos { }
        if (!initialFocus.tryRequestFocus()) {
            // 账号很多时上次用的那个在屏幕外面，还没有显示出来
            listState.scrollToItem(accounts.indexOfFirst { it.key == initialKey }.coerceAtLeast(0))
            withFrameNanos { }
            initialFocus.tryRequestFocus()
        }
    }
    Surface(modifier = modifier.fillMaxSize().announced(stringResource(R.string.login_choose_title))) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(text = stringResource(R.string.login_choose_title), style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(16.dp))
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth().focusRestorer(initialFocus),
                contentPadding = PaddingValues(horizontal = KoiDimens.SafeAreaHorizontal, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
            ) {
                items(accounts, key = { it.key }) { account ->
                    AccountCard(
                        account = account,
                        onClick = { onChoose(account) },
                        modifier = if (account.key == initialKey) Modifier.focusRequester(initialFocus) else Modifier,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(onClick = onAddAccount) { Text(stringResource(R.string.login_choose_add)) }
            Text(
                text = when {
                    accounts.none { it.locked } -> ""
                    settingsLocked -> stringResource(R.string.login_choose_forgot_locked)
                    else -> stringResource(R.string.login_choose_forgot)
                },
                modifier = Modifier.padding(top = 16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AccountCard(account: ChooserAccount, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier.width(CardWidth),
        shape = CardDefaults.shape(CardShape),
        scale = CardDefaults.scale(focusedScale = 1.05f),
        border = CardDefaults.border(
            focusedBorder = Border(BorderStroke(3.dp, MaterialTheme.colorScheme.onSurface), shape = CardShape),
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AccountAvatar(userName = account.name, image = account.avatar, size = 56.dp)
            Row(
                modifier = Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = account.name,
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (account.locked) {
                    KoiIcon(
                        icon = KoiIcons.Lock,
                        contentDescription = stringResource(R.string.login_choose_locked),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                text = account.serverName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val CardWidth = 180.dp
private val CardShape = RoundedCornerShape(12.dp)

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun AccountChooserPreview() {
    KoiTheme {
        AccountChooserContent(
            accounts = listOf(
                ChooserAccount("s/1", "小明", "家里的服务器", avatar = null, locked = true, lastUsed = true),
                ChooserAccount("s/2", "小红", "家里的服务器", avatar = null, locked = false, lastUsed = false),
            ),
            onChoose = {},
            onAddAccount = {},
        )
    }
}
