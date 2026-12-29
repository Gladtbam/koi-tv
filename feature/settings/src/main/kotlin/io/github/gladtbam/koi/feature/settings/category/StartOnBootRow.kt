package io.github.gladtbam.koi.feature.settings.category

import android.content.ActivityNotFoundException
import android.content.Context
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.boot.StartOnBoot
import io.github.gladtbam.koi.core.data.boot.StartOnBootState
import io.github.gladtbam.koi.core.ui.PromptDialog
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.feature.settings.R
import javax.inject.Inject

@HiltViewModel
class StartOnBootViewModel @Inject constructor(private val startOnBoot: StartOnBoot) : ViewModel() {
    val state = startOnBoot.state

    fun set(enabled: Boolean) = startOnBoot.set(enabled)

    fun refresh() = startOnBoot.refresh()
}

/** 打开时提示要去系统设置里允许，或者说明这台设备做不到。 */
private enum class BootPrompt { ASK_PERMISSION, NOT_SUPPORTED }

/** “开机自动打开 Koi”。Android 10 起要先在系统设置里允许 Koi 显示在其他应用上层，允许之前开关显示为关。 */
@Composable
internal fun StartOnBootRow(modifier: Modifier = Modifier, viewModel: StartOnBootViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var prompt by remember { mutableStateOf<BootPrompt?>(null) }
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    SwitchSettingRow(
        title = stringResource(R.string.settings_start_on_boot),
        checked = state == StartOnBootState.ON,
        onChange = { enabled ->
            viewModel.set(enabled)
            if (viewModel.state.value == StartOnBootState.NEEDS_PERMISSION) prompt = BootPrompt.ASK_PERMISSION
        },
        modifier = modifier,
        detail = stringResource(
            if (state == StartOnBootState.NEEDS_PERMISSION) {
                R.string.settings_start_on_boot_blocked
            } else {
                R.string.settings_start_on_boot_detail
            },
        ),
    )
    prompt?.let { shown ->
        fun giveUp() {
            prompt = null
            viewModel.set(false)
        }
        BootPromptDialog(
            prompt = shown,
            onOpenSettings = { prompt = if (openOverlaySettings(context)) null else BootPrompt.NOT_SUPPORTED },
            onDismiss = ::giveUp,
        )
    }
}

private fun openOverlaySettings(context: Context): Boolean = try {
    context.startActivity(StartOnBoot.permissionIntent(context))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    // 有的系统有这一页，但不让别的应用打开
    false
}

@Composable
private fun BootPromptDialog(prompt: BootPrompt, onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    val title = stringResource(R.string.settings_start_on_boot)
    val detail = stringResource(
        when (prompt) {
            BootPrompt.ASK_PERMISSION -> R.string.settings_start_on_boot_permission
            BootPrompt.NOT_SUPPORTED -> R.string.settings_start_on_boot_unsupported
        },
    )
    PromptDialog(spoken = spokenList(title, detail), onDismiss = onDismiss) { initialFocus ->
        Text(text = title, style = MaterialTheme.typography.titleLarge)
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            when (prompt) {
                BootPrompt.ASK_PERMISSION -> {
                    Button(onClick = onOpenSettings, modifier = Modifier.focusRequester(initialFocus)) {
                        Text(stringResource(R.string.settings_start_on_boot_open_settings))
                    }
                    Button(onClick = onDismiss) { Text(stringResource(R.string.settings_start_on_boot_cancel)) }
                }
                BootPrompt.NOT_SUPPORTED -> Button(
                    onClick = onDismiss,
                    modifier = Modifier.focusRequester(initialFocus),
                ) {
                    Text(stringResource(R.string.settings_start_on_boot_close))
                }
            }
        }
    }
}
