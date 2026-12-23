package io.github.gladtbam.koi.feature.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.component.KoiTextField
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.CertificateDialog
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.tryRequestFocus

/** 选择服务器：左边是局域网里自动发现的服务器，右边手动输入地址。 */
@Composable
fun ServerSelectScreen(
    onServerConnected: (ServerInfo) -> Unit,
    onPhoneLogin: (address: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ServerSelectViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.connectedServer) {
        val server = uiState.connectedServer ?: return@LaunchedEffect
        onServerConnected(server)
        viewModel.onConnectedHandled()
    }

    ServerSelectContent(
        uiState = uiState,
        onConnect = viewModel::connect,
        onDiscoverAgain = viewModel::discover,
        onPhoneLogin = onPhoneLogin,
        modifier = modifier,
    )
    uiState.untrusted?.let { CertificateDialog(it, onTrust = viewModel::trustCertificate, onDismiss = viewModel::rejectCertificate) }
}

@Composable
internal fun ServerSelectContent(
    uiState: ServerSelectUiState,
    onConnect: (String) -> Unit,
    onDiscoverAgain: () -> Unit,
    onPhoneLogin: (address: String) -> Unit,
    modifier: Modifier = Modifier,
    address: TextFieldState = rememberTextFieldState(),
) {
    val addressFocus = remember { FocusRequester() }
    val firstServerFocus = remember { FocusRequester() }
    var addressFocused by remember { mutableStateOf(false) }

    val submit: () -> Unit = {
        if (address.text.isBlank()) addressFocus.tryRequestFocus() else onConnect(address.text.toString())
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        addressFocus.tryRequestFocus()
    }
    // 发现第一台服务器时，如果用户还没开始输入地址，就把焦点移过去，按确认键即可连接
    val hasDiscovered = uiState.discovered.isNotEmpty()
    LaunchedEffect(hasDiscovered) {
        if (hasDiscovered && addressFocused && address.text.isEmpty()) {
            // 列表项在下一帧排版后才存在，等一帧再移焦点
            withFrameNanos { }
            firstServerFocus.tryRequestFocus()
        }
    }

    Surface(modifier = modifier.fillMaxSize().announced(stringResource(R.string.login_server_title))) {
        Column(
            modifier = Modifier.padding(
                horizontal = KoiDimens.SafeAreaHorizontal,
                vertical = KoiDimens.SafeAreaVertical,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = stringResource(R.string.login_server_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                text = stringResource(R.string.login_server_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(KoiDimens.ColumnGap),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.login_discovered_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    when {
                        uiState.discovered.isNotEmpty() -> DiscoveredServerList(
                            servers = uiState.discovered,
                            onConnect = onConnect,
                            firstItemFocus = firstServerFocus,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        uiState.searching -> HintText(stringResource(R.string.login_discovering))
                        else -> HintText(stringResource(R.string.login_discovered_none))
                    }
                    if (!uiState.searching) {
                        // 搜索时这个按钮会消失：先把焦点交给地址输入框，找到服务器后再移到第一台上
                        Button(
                            onClick = {
                                addressFocus.tryRequestFocus()
                                onDiscoverAgain()
                            },
                        ) {
                            Text(text = stringResource(R.string.login_discover_again))
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(text = stringResource(R.string.login_manual_title), style = MaterialTheme.typography.titleMedium)
                    KoiTextField(
                        state = address,
                        label = stringResource(R.string.login_address_label),
                        placeholder = stringResource(R.string.login_address_placeholder),
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                        onImeAction = submit,
                        modifier = Modifier
                            .focusRequester(addressFocus)
                            .onFocusChanged { addressFocused = it.hasFocus },
                    )
                    // 连接中也保持可以获得焦点，避免焦点所在的按钮被禁用后焦点丢失
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = submit) {
                            Text(
                                text = stringResource(
                                    if (uiState.connecting) R.string.login_connecting else R.string.login_connect,
                                ),
                            )
                        }
                        PhoneLoginButton(
                            // 已经输入了地址，或者局域网里找到了服务器时，手机上先填好
                            onClick = {
                                onPhoneLogin(address.text.trim().toString().ifEmpty { uiState.discovered.firstOrNull()?.address.orEmpty() })
                            },
                        )
                    }
                    uiState.error?.let { ErrorText(it) }
                }
            }
        }
    }
}

@Composable
private fun DiscoveredServerList(
    servers: List<DiscoveredServer>,
    onConnect: (String) -> Unit,
    firstItemFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(servers, key = { _, server -> server.id }) { index, server ->
            ActionListItem(
                onClick = { onConnect(server.address) },
                headlineContent = { Text(text = server.name) },
                supportingContent = { Text(text = server.address) },
                modifier = if (index == 0) Modifier.focusRequester(firstItemFocus) else Modifier,
            )
        }
    }
}

@Composable
internal fun PhoneLoginButton(onClick: () -> Unit) {
    Button(onClick = onClick) {
        Text(text = stringResource(R.string.login_with_phone))
    }
}

@Composable
internal fun HintText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun ErrorText(error: ServerError, modifier: Modifier = Modifier) {
    val text = stringResource(error.messageRes())
    Text(
        text = text,
        modifier = modifier.fillMaxWidth().spokenNow(text),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.error,
    )
}

@Preview(device = "id:tv_1080p")
@Composable
private fun ServerSelectPreview() {
    KoiTheme {
        ServerSelectContent(
            uiState = ServerSelectUiState(
                discovered = listOf(
                    DiscoveredServer(id = "1", name = "家里的 NAS", address = "http://192.168.1.10:8096"),
                    DiscoveredServer(id = "2", name = "书房电脑", address = "http://192.168.1.23:8096"),
                ),
                error = ServerError.UNREACHABLE,
            ),
            onConnect = {},
            onDiscoverAgain = {},
            onPhoneLogin = {},
        )
    }
}
