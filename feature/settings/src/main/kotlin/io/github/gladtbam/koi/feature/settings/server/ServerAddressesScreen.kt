package io.github.gladtbam.koi.feature.settings.server

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.AddAddressResult
import io.github.gladtbam.koi.core.designsystem.component.KoiTextField
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.CertificateDialog
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.ContentMaxWidth
import io.github.gladtbam.koi.feature.settings.R

/** 设置里的“服务器地址”：按下一个地址，从右侧选上移、下移或删除；下面可以添加新地址。 */
@Composable
fun ServerAddressesScreen(modifier: Modifier = Modifier, viewModel: ServerAddressesViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ServerAddressesContent(state, viewModel::onAction, viewModel::add, viewModel::addUnverified, modifier)
    (state.result as? AddAddressResult.Failed)?.certificate?.let { certificate ->
        CertificateDialog(certificate, onTrust = viewModel::trustCertificate, onDismiss = viewModel::rejectCertificate)
    }
}

@Composable
internal fun ServerAddressesContent(
    state: ServerAddressesUiState,
    onAction: (String, AddressAction) -> Unit,
    onAdd: (String) -> Unit,
    onAddUnverified: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, state.addresses.isNotEmpty())
    var editing by remember { mutableStateOf<String?>(null) }
    val addButton = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val input = rememberTextFieldState()
    val canAddAnyway = (state.result as? AddAddressResult.Failed)?.unverifiedAddress != null
    LaunchedEffect(state.result) { if (state.result == AddAddressResult.Added) input.clearText() }

    Surface(modifier = modifier.fillMaxSize().announced(stringResource(R.string.server_addresses_title))) {
        Column(
            modifier = Modifier.padding(
                start = KoiDimens.SafeAreaHorizontal,
                end = KoiDimens.SafeAreaHorizontal,
                top = KoiDimens.SafeAreaVertical,
            ),
        ) {
            Text(text = stringResource(R.string.server_addresses_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                text = stringResource(R.string.server_addresses_intro, state.serverName),
                modifier = Modifier
                    .widthIn(max = ContentMaxWidth)
                    .padding(vertical = 4.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxHeight()
                    .focusMemoryContainer(focusMemory),
                contentPadding = PaddingValues(top = 8.dp, bottom = KoiDimens.SafeAreaVertical),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.addresses, key = { "address/$it" }) { address ->
                    ActionListItem(
                        onClick = { if (state.addresses.size > 1) editing = address },
                        modifier = Modifier.restorableFocus(
                            focusMemory,
                            key = "address/$address",
                            isDefault = address == state.addresses.first(),
                        ),
                        headlineContent = { Text(address, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingContent = if (address == state.current) {
                            { Text(stringResource(R.string.server_addresses_current)) }
                        } else {
                            null
                        },
                    )
                }
                item(key = "input") {
                    KoiTextField(
                        state = input,
                        label = stringResource(R.string.server_addresses_add_label),
                        placeholder = stringResource(R.string.server_addresses_add_placeholder),
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                        onImeAction = { onAdd(input.text.toString()) },
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
                item(key = "add") {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        // 连接中也保持可以获得焦点，避免焦点所在的按钮被禁用后焦点丢失
                        Button(onClick = { onAdd(input.text.toString()) }, modifier = Modifier.focusRequester(addButton)) {
                            Text(stringResource(if (state.adding) R.string.server_addresses_adding else R.string.server_addresses_add))
                        }
                        if (canAddAnyway) {
                            // 添加后这个按钮会消失，先把焦点交给旁边的“添加”，免得焦点丢掉
                            Button(
                                onClick = {
                                    addButton.tryRequestFocus()
                                    onAddUnverified()
                                },
                            ) { Text(stringResource(R.string.server_addresses_add_anyway)) }
                        }
                    }
                }
                resultText(state.result)?.let { text ->
                    item(key = "result") {
                        val lines = listOfNotNull(
                            stringResource(text),
                            stringResource(R.string.server_addresses_add_anyway_hint).takeIf { canAddAnyway },
                        )
                        Text(
                            text = lines.joinToString("\n"),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (state.result == AddAddressResult.Added) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        )
                    }
                }
            }
        }
    }

    editing?.let { address ->
        ChoicePanel(
            title = address,
            options = state.addresses.actionsFor(address),
            isSelected = { false },
            label = { stringResource(it.label()) },
            onSelect = { action ->
                // 删掉后这一行会消失，先把焦点移到相邻的一行
                if (action == AddressAction.REMOVE) {
                    focusManager.moveFocus(if (address == state.addresses.first()) FocusDirection.Down else FocusDirection.Up)
                }
                onAction(address, action)
            },
            onDismiss = { editing = null },
            showSelection = false,
        )
    }
}

@StringRes
private fun AddressAction.label(): Int = when (this) {
    AddressAction.MOVE_UP -> R.string.home_layout_action_up
    AddressAction.MOVE_DOWN -> R.string.home_layout_action_down
    AddressAction.REMOVE -> R.string.server_addresses_remove
}

@StringRes
private fun resultText(result: AddAddressResult?): Int? = when (result) {
    null -> null
    AddAddressResult.Added -> R.string.server_addresses_added
    AddAddressResult.Duplicate -> R.string.server_addresses_duplicate
    AddAddressResult.OtherServer -> R.string.server_addresses_other_server
    is AddAddressResult.Failed -> when (result.error) {
        ServerError.INVALID_ADDRESS -> R.string.server_addresses_error_invalid
        ServerError.NOT_A_SERVER -> R.string.server_addresses_error_not_a_server
        ServerError.SECURE_CONNECTION_FAILED -> R.string.server_addresses_error_secure_connection
        else -> R.string.server_addresses_error_unreachable
    }
}

@Preview(device = "id:tv_1080p")
@Composable
private fun ServerAddressesPreview() {
    KoiTheme {
        ServerAddressesContent(
            state = ServerAddressesUiState(
                serverName = "家里的 NAS",
                addresses = listOf("http://192.168.1.10:8096", "https://nas.example.com"),
                current = "http://192.168.1.10:8096",
                result = AddAddressResult.Failed(ServerError.UNREACHABLE, "https://media.example.com"),
            ),
            onAction = { _, _ -> },
            onAdd = {},
            onAddUnverified = {},
        )
    }
}
