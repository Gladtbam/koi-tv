package io.github.gladtbam.koi.feature.settings.server

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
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
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.AddAddressResult
import io.github.gladtbam.koi.core.data.AddressSpeed
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.designsystem.component.KoiTextField
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.PhoneField
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.CertificateDialog
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.MediaNumbers
import io.github.gladtbam.koi.core.ui.PhoneInputButton
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.connectionText
import io.github.gladtbam.koi.core.ui.focusLine
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsListPage
import io.github.gladtbam.koi.feature.settings.category.SwitchSettingRow

/** 设置里的“服务器地址”：按下一个地址，从右侧选优先使用、上移、下移或删除；下面可以测速、自动选最快的和添加新地址。 */
@Composable
fun ServerAddressesScreen(modifier: Modifier = Modifier, viewModel: ServerAddressesViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ServerAddressesContent(
        state = state,
        onAction = viewModel::onAction,
        onTestSpeeds = viewModel::testSpeeds,
        onSetAutomatic = viewModel::setAutomatic,
        onAdd = viewModel::add,
        onAddUnverified = viewModel::addUnverified,
        modifier = modifier,
    )
    (state.result as? AddAddressResult.Failed)?.certificate?.let { certificate ->
        CertificateDialog(certificate, onTrust = viewModel::trustCertificate, onDismiss = viewModel::rejectCertificate)
    }
}

@Composable
internal fun ServerAddressesContent(
    state: ServerAddressesUiState,
    onAction: (String, AddressAction) -> Unit,
    onTestSpeeds: () -> Unit,
    onSetAutomatic: (Boolean) -> Unit,
    onAdd: (String) -> Unit,
    onAddUnverified: () -> Unit,
    modifier: Modifier = Modifier,
) {
    RefuseRemoteInput()
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, state.addresses.isNotEmpty())
    var editing by remember { mutableStateOf<String?>(null) }
    val addButton = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val input = rememberTextFieldState()
    val canAddAnyway = state.result?.canAddAnyway != null
    LaunchedEffect(state.result) { if (state.result == AddAddressResult.Added) input.clearText() }
    val result = resultText(state.result)?.let { text ->
        listOfNotNull(
            text,
            stringResource(R.string.server_addresses_add_anyway_hint)
                .takeIf { canAddAnyway && state.result is AddAddressResult.Failed },
        ).joinToString("\n")
    }

    SettingsListPage(
        title = stringResource(R.string.server_addresses_title),
        intro = stringResource(
            if (state.automatic && state.hasSeveral) {
                R.string.server_addresses_intro_fastest
            } else {
                R.string.server_addresses_intro
            },
            state.serverName,
        ),
        focusMemory = focusMemory,
        // 地址多时结果可能在屏幕外，读屏也要念，所以不放在列表里
        modifier = modifier.spokenNow(result),
    ) {
        items(state.addresses, key = { "address/$it" }) { address ->
            ActionListItem(
                onClick = { if (state.hasSeveral) editing = address },
                modifier = Modifier.restorableFocus(
                    focusMemory,
                    key = "address/$address",
                    isDefault = address == state.addresses.first(),
                ),
                headlineContent = { Text(address, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                // 没测过也占一行：测的时候行变高，上面的会被顶出屏幕
                supportingContent = if (state.hasSeveral) {
                    { Text(state.speeds[address]?.text() ?: stringResource(R.string.server_addresses_untested)) }
                } else {
                    null
                },
                trailingContent = if (address == state.current) {
                    { Text(stringResource(R.string.server_addresses_current)) }
                } else {
                    null
                },
            )
        }
        if (state.hasSeveral) {
            item(key = "automatic") {
                SwitchSettingRow(
                    title = stringResource(R.string.server_addresses_automatic),
                    checked = state.automatic,
                    onChange = onSetAutomatic,
                    detail = stringResource(R.string.server_addresses_automatic_detail),
                    modifier = Modifier.padding(top = 8.dp).restorableFocus(focusMemory, key = "automatic"),
                )
            }
            item(key = "test") {
                Box(Modifier.focusLine()) {
                    Button(onClick = onTestSpeeds, modifier = Modifier.restorableFocus(focusMemory, key = "test")) {
                        Text(
                            stringResource(
                                if (state.testing) R.string.connection_testing else R.string.server_addresses_test,
                            ),
                        )
                    }
                }
            }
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.focusLine(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    // 连接中也保持可以获得焦点，避免焦点所在的按钮被禁用后焦点丢失
                    Button(onClick = { onAdd(input.text.toString()) }, modifier = Modifier.focusRequester(addButton)) {
                        Text(
                            stringResource(
                                if (state.adding) R.string.server_addresses_adding else R.string.server_addresses_add,
                            ),
                        )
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
                    PhoneInputButton(
                        form = { mapOf(PhoneField.SERVER_ADDRESS to input.text.toString()) },
                        onFilled = { filled ->
                            filled[PhoneField.SERVER_ADDRESS]?.let(input::setTextAndPlaceCursorAtEnd)
                            addButton.tryRequestFocus()
                        },
                    )
                }
                // 和按钮放在同一项里：单独一项时在屏幕外，列表根本不会排它
                if (result != null) ResultText(result, added = state.result == AddAddressResult.Added)
            }
        }
    }

    editing?.let { address ->
        ChoicePanel(
            title = address,
            options = state.addresses.actionsFor(address, state.automatic),
            isSelected = { false },
            label = { stringResource(it.label()) },
            onSelect = { action ->
                // 删掉后这一行会消失，先把焦点移到相邻的一行
                if (action == AddressAction.REMOVE) {
                    focusManager.moveFocus(
                        if (address == state.addresses.first()) FocusDirection.Down else FocusDirection.Up,
                    )
                }
                onAction(address, action)
            },
            onDismiss = { editing = null },
            showSelection = false,
        )
    }
}

@Composable
private fun ResultText(text: String, added: Boolean) {
    val shown = remember { BringIntoViewRequester() }
    LaunchedEffect(text) { shown.bringIntoView() }
    Text(
        text = text,
        modifier = Modifier.bringIntoViewRequester(shown),
        style = MaterialTheme.typography.bodyLarge,
        color = if (added) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun AddressSpeed.text(): String = when (this) {
    AddressSpeed.Testing -> stringResource(R.string.connection_testing)
    AddressSpeed.Unreachable -> stringResource(R.string.server_addresses_error_unreachable)
    is AddressSpeed.Measured ->
        stringResource(R.string.server_addresses_speed, latencyMillis.toInt(), MediaNumbers.bitrate(bitsPerSecond))
}

@StringRes
private fun AddressAction.label(): Int = when (this) {
    AddressAction.USE_FIRST -> R.string.server_addresses_use_first
    AddressAction.MOVE_UP -> R.string.home_layout_action_up
    AddressAction.MOVE_DOWN -> R.string.home_layout_action_down
    AddressAction.REMOVE -> R.string.server_addresses_remove
}

@Composable
private fun resultText(result: AddAddressResult?): String? = when (result) {
    null -> null
    AddAddressResult.Added -> stringResource(R.string.server_addresses_added)
    AddAddressResult.Duplicate -> stringResource(R.string.server_addresses_duplicate)
    AddAddressResult.OtherServer -> stringResource(R.string.server_addresses_other_server)
    is AddAddressResult.Redirected -> stringResource(R.string.server_addresses_redirected, result.address)
    is AddAddressResult.Failed -> result.error.connectionText(
        otherwise = when (result.error) {
            ServerError.INVALID_ADDRESS -> R.string.server_addresses_error_invalid
            ServerError.NOT_A_SERVER -> R.string.server_addresses_error_not_a_server
            ServerError.SECURE_CONNECTION_FAILED -> R.string.server_addresses_error_secure_connection
            else -> R.string.server_addresses_error_unreachable
        },
    )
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
                speeds = mapOf("http://192.168.1.10:8096" to AddressSpeed.Measured(2, 640_000_000)),
                result = AddAddressResult.Failed(ServerError.UNREACHABLE, "https://media.example.com"),
            ),
            onAction = { _, _ -> },
            onTestSpeeds = {},
            onSetAutomatic = {},
            onAdd = {},
            onAddUnverified = {},
        )
    }
}
