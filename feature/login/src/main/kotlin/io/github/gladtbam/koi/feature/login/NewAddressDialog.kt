package io.github.gladtbam.koi.feature.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.ui.PromptDialog
import io.github.gladtbam.koi.core.ui.spokenList

/** 没用过的地址是从哪里来的。 */
internal enum class NewAddressSource {
    /** 手机上填的。 */
    PHONE,

    /** 局域网里的设备报来的。 */
    LOCAL_NETWORK,

    /** 电视上填的地址转到了这里。 */
    REDIRECT,
}

/** [server] 电视上保存过，但没有用过这个地址时，问要不要添加。 */
@Composable
internal fun NewAddressDialog(server: ServerInfo, source: NewAddressSource, onAdd: () -> Unit, onDismiss: () -> Unit) {
    val fromPhone = source == NewAddressSource.PHONE
    RefuseRemoteInput()
    val title = stringResource(R.string.login_new_address_title)
    val body = stringResource(
        when (source) {
            NewAddressSource.PHONE -> R.string.login_new_address_body
            NewAddressSource.LOCAL_NETWORK -> R.string.login_new_address_found
            NewAddressSource.REDIRECT -> R.string.login_new_address_redirected
        },
        server.name,
    )
    val warning = stringResource(
        if (fromPhone) R.string.login_new_address_warning else R.string.login_new_address_found_warning,
    )
    val addText = if (fromPhone) R.string.login_new_address_add else R.string.login_new_address_found_add
    PromptDialog(
        spoken = spokenList(title, body, server.baseUrl, warning),
        onDismiss = onDismiss,
        maxWidth = 760.dp,
    ) { initialFocus ->
        Text(title, style = MaterialTheme.typography.titleLarge)
        // 名称和地址都是对方报的，再长也不能把说明挤出屏幕。域名最长 253 个字符，要显示完整：看不到末尾会认错
        Text(body, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(
            server.baseUrl,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
        )
        Text(warning, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // 焦点默认在“不添加”，连按确认键不会误点
            Button(onClick = onDismiss, modifier = Modifier.focusRequester(initialFocus)) {
                Text(stringResource(R.string.login_new_address_reject))
            }
            OutlinedButton(onClick = onAdd) { Text(stringResource(addText)) }
        }
    }
}

@Preview(device = "id:tv_1080p")
@Composable
private fun NewAddressDialogPreview() {
    KoiTheme {
        NewAddressDialog(
            source = NewAddressSource.LOCAL_NETWORK,
            server = ServerInfo("id", "家里的 NAS", "10.11.0", ServerType.JELLYFIN, "https://nas.example.com:8920"),
            onAdd = {},
            onDismiss = {},
        )
    }
}
