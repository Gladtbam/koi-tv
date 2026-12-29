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

/** [server] 电视上保存过，但没有用过这个地址时，问要不要添加。地址是局域网里找到的（[found]），或者手机上提交的。 */
@Composable
internal fun NewAddressDialog(server: ServerInfo, found: Boolean, onAdd: () -> Unit, onDismiss: () -> Unit) {
    RefuseRemoteInput()
    val title = stringResource(R.string.login_new_address_title)
    val body = stringResource(
        if (found) R.string.login_new_address_found else R.string.login_new_address_body,
        server.name,
    )
    val warning = stringResource(
        if (found) R.string.login_new_address_found_warning else R.string.login_new_address_warning,
    )
    val addText = if (found) R.string.login_new_address_found_add else R.string.login_new_address_add
    PromptDialog(
        spoken = spokenList(title, body, server.baseUrl, warning),
        onDismiss = onDismiss,
        maxWidth = 760.dp,
    ) { initialFocus ->
        Text(title, style = MaterialTheme.typography.titleLarge)
        // 名称和地址都是对方报的，再长也不能把说明挤出屏幕
        Text(body, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(
            server.baseUrl,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 3,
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
            found = true,
            server = ServerInfo("id", "家里的 NAS", "10.11.0", ServerType.JELLYFIN, "https://nas.example.com:8920"),
            onAdd = {},
            onDismiss = {},
        )
    }
}
