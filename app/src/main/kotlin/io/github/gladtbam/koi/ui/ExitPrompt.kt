package io.github.gladtbam.koi.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.R
import io.github.gladtbam.koi.core.ui.PromptDialog

/**
 * 按返回键要离开 Koi 时先问一句，免得一路按返回时不小心退出。[atRoot] 是已经在最外层的页面，再返回就是离开应用。
 * 焦点在“退出”上，按确认键退出，按返回键留下。
 *
 * 要放在页面导航之前：后注册的返回处理先生效，页面自己处理返回键时不会走到这里。
 */
@Composable
internal fun ExitPrompt(atRoot: Boolean) {
    var open by remember { mutableStateOf(false) }
    BackHandler(enabled = atRoot) { open = true }
    if (!open) return
    val activity = LocalActivity.current
    val title = stringResource(R.string.exit_title)
    PromptDialog(spoken = title, onDismiss = { open = false }) { initialFocus ->
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = {
                    open = false
                    activity?.finish()
                },
                modifier = Modifier.focusRequester(initialFocus),
            ) {
                Text(stringResource(R.string.exit_confirm))
            }
            OutlinedButton(onClick = { open = false }) { Text(stringResource(R.string.exit_cancel)) }
        }
    }
}
