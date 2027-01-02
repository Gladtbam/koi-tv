package io.github.gladtbam.koi.feature.settings.server

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.ui.MessagePrompt
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.category.LinkSettingRow

/** “扫描媒体库”一行，确认后才向服务器请求，结果写在说明里。只给管理员显示。[accountKey] 换了时结果不留着，那是另一台服务器的。 */
@Composable
internal fun LibraryScanRow(
    accountKey: String,
    serverName: String,
    modifier: Modifier = Modifier,
    viewModel: LibraryScanViewModel = hiltViewModel(key = "libraryScan/$accountKey"),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf(false) }
    val result = when (state) {
        LibraryScanState.IDLE -> null
        LibraryScanState.REQUESTING -> stringResource(R.string.settings_scan_requesting)
        LibraryScanState.STARTED -> stringResource(R.string.settings_scan_started)
        LibraryScanState.FAILED -> stringResource(R.string.settings_scan_failed)
    }
    LinkSettingRow(
        title = stringResource(R.string.settings_scan),
        detail = result ?: stringResource(R.string.settings_scan_detail, serverName),
        onClick = { asking = true },
        modifier = modifier.spokenNow(result),
    )
    if (!asking) return
    MessagePrompt(
        title = stringResource(R.string.settings_scan_confirm_title, serverName),
        body = stringResource(R.string.settings_scan_confirm_body),
        first = R.string.settings_scan_confirm to {
            asking = false
            viewModel.scan()
        },
        second = R.string.settings_scan_cancel to { asking = false },
        onDismiss = { asking = false },
    )
}
