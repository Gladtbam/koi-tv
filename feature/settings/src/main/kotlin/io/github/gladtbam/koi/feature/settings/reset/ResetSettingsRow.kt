package io.github.gladtbam.koi.feature.settings.reset

import androidx.annotation.StringRes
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
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.SettingsGroup
import io.github.gladtbam.koi.core.data.SettingsReset
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.PromptDialog
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.category.LinkSettingRow
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 恢复哪些：某一个分类，或者全部。 */
enum class ResetScope(
    internal val groups: Set<SettingsGroup>,
    @param:StringRes internal val title: Int,
    @param:StringRes internal val detail: Int,
) {
    INTERFACE(setOf(SettingsGroup.INTERFACE), R.string.settings_interface, R.string.settings_reset_interface),
    PLAYBACK(setOf(SettingsGroup.PLAYBACK), R.string.settings_playback, R.string.settings_reset_playback),
    AUDIO(setOf(SettingsGroup.AUDIO), R.string.settings_audio, R.string.settings_reset_audio),
    SUBTITLES(setOf(SettingsGroup.SUBTITLES), R.string.settings_subtitles, R.string.settings_reset_subtitles),
    REMOTE(setOf(SettingsGroup.REMOTE), R.string.settings_remote, R.string.settings_reset_remote),
    ALL(SettingsGroup.entries.toSet(), R.string.settings_reset_all, R.string.settings_reset_all_detail),
}

@HiltViewModel
class ResetSettingsViewModel @Inject constructor(private val settings: SettingsReset) : ViewModel() {
    private val _done = MutableStateFlow<ResetScope?>(null)

    /** 刚恢复了的，过一会儿就清掉：一直写着的话，换到别的行再回来又念一遍。 */
    val done: StateFlow<ResetScope?> = _done

    private var resetting: Job? = null

    fun reset(scope: ResetScope) {
        _done.value = null
        resetting?.cancel()
        resetting = viewModelScope.launch {
            // 分几处保存：中途离开页面也要全部做完，不能只恢复一半
            withContext(NonCancellable) { settings.reset(scope.groups) }
            _done.value = scope
            delay(RESULT_SHOWN_MS)
            _done.value = null
        }
    }
}

internal const val RESULT_SHOWN_MS = 10_000L

/** “恢复默认设置”：先从右侧选恢复哪一类，再确认。 */
@Composable
internal fun ResetSettingsRow(modifier: Modifier = Modifier, viewModel: ResetSettingsViewModel = hiltViewModel()) {
    val done by viewModel.done.collectAsStateWithLifecycle()
    var choosing by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<ResetScope?>(null) }
    val result = done?.let { stringResource(R.string.settings_reset_done, stringResource(it.title)) }
    LinkSettingRow(
        title = stringResource(R.string.settings_reset),
        detail = result ?: stringResource(R.string.settings_reset_detail),
        onClick = { choosing = true },
        modifier = modifier.spokenNow(result),
    )
    if (choosing) {
        ChoicePanel(
            title = stringResource(R.string.settings_reset),
            options = ResetScope.entries,
            isSelected = { false },
            label = { stringResource(it.title) },
            onSelect = { confirming = it },
            onDismiss = { choosing = false },
            showSelection = false,
        )
    }
    confirming?.let { scope ->
        ConfirmReset(
            scope = scope,
            onConfirm = {
                confirming = null
                viewModel.reset(scope)
            },
            onDismiss = { confirming = null },
        )
    }
}

@Composable
private fun ConfirmReset(scope: ResetScope, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    RefuseRemoteInput()
    val title = if (scope == ResetScope.ALL) {
        stringResource(R.string.settings_reset_confirm_all)
    } else {
        stringResource(R.string.settings_reset_confirm, stringResource(scope.title))
    }
    val body = stringResource(scope.detail)
    val note = stringResource(R.string.settings_reset_note)
    PromptDialog(spoken = spokenList(title, body, note), onDismiss = onDismiss) { initialFocus ->
        Text(text = title, style = MaterialTheme.typography.titleLarge)
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = note,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // 改回去以后找不回来，焦点先放在取消上
            Button(onClick = onDismiss, modifier = Modifier.focusRequester(initialFocus)) {
                Text(stringResource(R.string.settings_reset_cancel))
            }
            OutlinedButton(onClick = onConfirm) { Text(stringResource(R.string.settings_reset_do)) }
        }
    }
}
