package io.github.gladtbam.koi.feature.settings.server

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.designsystem.component.KoiTextField
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.focusLine
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsListPage

/** “加密 DNS”：电视解析不到服务器的域名时，Koi 自己的连接用它解析。设置里和登录页都能打开。 */
@Composable
fun EncryptedDnsScreen(modifier: Modifier = Modifier, viewModel: EncryptedDnsViewModel = hiltViewModel()) {
    val address by viewModel.address.collectAsStateWithLifecycle()
    val result by viewModel.result.collectAsStateWithLifecycle()
    EncryptedDnsContent(address, result, viewModel::save, viewModel::remove, modifier)
}

@Composable
internal fun EncryptedDnsContent(
    address: String?,
    result: DnsResult?,
    onSave: (String) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    RefuseRemoteInput()
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, true)
    val saveButton = remember { FocusRequester() }
    val input = rememberTextFieldState()
    // 保存后换成统一的写法，清除后清空
    LaunchedEffect(address) {
        address?.let { input.setTextAndPlaceCursorAtEnd(it) } ?: input.clearText()
    }

    SettingsListPage(
        title = stringResource(R.string.settings_dns),
        intro = stringResource(R.string.dns_intro),
        focusMemory = focusMemory,
        modifier = modifier.spokenNow(result?.let { stringResource(it.text()) }),
    ) {
        item(key = "input") {
            KoiTextField(
                state = input,
                label = stringResource(R.string.dns_label),
                placeholder = stringResource(R.string.dns_placeholder),
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
                onImeAction = { onSave(input.text.toString()) },
                modifier = Modifier
                    .padding(top = 8.dp)
                    .restorableFocus(focusMemory, key = "input", isDefault = true),
            )
        }
        item(key = "actions") {
            Row(Modifier.focusLine(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { onSave(input.text.toString()) }, modifier = Modifier.focusRequester(saveButton)) {
                    Text(stringResource(R.string.dns_save))
                }
                if (address != null) {
                    // 清除后这个按钮会消失，先把焦点交给“保存”
                    OutlinedButton(
                        onClick = {
                            saveButton.tryRequestFocus()
                            onRemove()
                        },
                    ) { Text(stringResource(R.string.dns_remove)) }
                }
            }
        }
        result?.let {
            item(key = "result") {
                val failed = it == DnsResult.INVALID || it == DnsResult.UNREACHABLE
                Text(
                    text = stringResource(it.text()),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@StringRes
private fun DnsResult.text(): Int = when (this) {
    DnsResult.INVALID -> R.string.dns_invalid
    DnsResult.TESTING -> R.string.dns_testing
    DnsResult.WORKS -> R.string.dns_works
    DnsResult.UNREACHABLE -> R.string.dns_unreachable
    DnsResult.REMOVED -> R.string.dns_removed
}

@Preview(device = "id:tv_1080p")
@Composable
private fun EncryptedDnsPreview() {
    KoiTheme {
        EncryptedDnsContent("https://dns.example.com/dns-query", DnsResult.WORKS, onSave = {}, onRemove = {})
    }
}
