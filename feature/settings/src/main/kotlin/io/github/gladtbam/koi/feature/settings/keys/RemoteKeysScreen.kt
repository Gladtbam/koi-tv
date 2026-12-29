package io.github.gladtbam.koi.feature.settings.keys

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.designsystem.KoiDialog
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.remoteActionDetail
import io.github.gladtbam.koi.core.ui.remoteActionText
import io.github.gladtbam.koi.core.ui.remoteKeyName
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsListPage

/**
 * 设置里的遥控器按键：列出各个键在播放页做什么，按下一行先选“按一下”或“长按”，再从右侧选操作。
 * “添加按键”先按一下遥控器上的键，再给它选操作，遥控器上任何键都能用。
 */
@Composable
fun RemoteKeysScreen(modifier: Modifier = Modifier, viewModel: RemoteKeysViewModel = hiltViewModel()) {
    val overrides by viewModel.overrides.collectAsStateWithLifecycle()
    val seekSeconds by viewModel.seekSeconds.collectAsStateWithLifecycle()
    val longPressOverrides by viewModel.longPressOverrides.collectAsStateWithLifecycle()
    RemoteKeysContent(
        overrides = overrides,
        longPressOverrides = longPressOverrides,
        onSetAction = viewModel::setAction,
        onSetLongPressAction = viewModel::setLongPressAction,
        onReset = viewModel::reset,
        seekSeconds = seekSeconds,
        modifier = modifier,
    )
}

/** 正在给 [keys] 选操作：[longPress] 为 true 时选长按的，否则选按一下的。 */
private data class KeyEdit(val keys: List<Int>, val longPress: Boolean)

@Composable
internal fun RemoteKeysContent(
    overrides: Map<Int, String>,
    longPressOverrides: Map<Int, String>,
    onSetAction: (List<Int>, RemoteAction) -> Unit,
    onSetLongPressAction: (List<Int>, RemoteAction) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    seekSeconds: SeekSeconds = SeekSeconds(),
) {
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, Unit)
    var capturing by remember { mutableStateOf(false) }
    // 先选按一下还是长按（[choosing]），再选操作（[editing]）；没有长按的键直接选按一下的操作
    var choosing by remember { mutableStateOf<List<Int>?>(null) }
    var editing by remember { mutableStateOf<KeyEdit?>(null) }
    val rows = remember(overrides, longPressOverrides) { keyRows(overrides, longPressOverrides) }
    val bindings =
        remember(overrides, longPressOverrides) { RemoteKeyBindings.resolveAll(overrides, longPressOverrides) }
    fun open(keys: List<Int>) {
        if (RemoteKeyBindings.hasLongPress(bindings.press[keys.first()])) {
            choosing = keys
        } else {
            editing = KeyEdit(keys, longPress = false)
        }
    }

    SettingsListPage(
        title = stringResource(R.string.remote_keys_title),
        intro = stringResource(R.string.remote_keys_intro),
        focusMemory = focusMemory,
        modifier = modifier,
        listModifier = Modifier.focusRestorer(),
    ) {
        item(key = "add") {
            ActionListItem(
                onClick = { capturing = true },
                modifier = Modifier.restorableFocus(focusMemory, key = "add", isDefault = true),
                headlineContent = { Text(stringResource(R.string.remote_keys_add)) },
                supportingContent = { Text(stringResource(R.string.remote_keys_add_detail)) },
            )
        }
        items(rows, key = { it.keys.joinToString() }) { row ->
            val key = "key/" + row.keys.joinToString()
            val longPress = row.longPress?.takeIf { it != RemoteAction.NONE }
            ActionListItem(
                onClick = { open(row.keys) },
                modifier = Modifier.restorableFocus(focusMemory, key = key),
                headlineContent = { Text(keyRowName(row.keys)) },
                supportingContent = longPress?.let {
                    { Text(stringResource(R.string.remote_keys_long_press_value, remoteActionText(it, seekSeconds))) }
                },
                trailingContent = { Text(remoteActionText(row.action, seekSeconds)) },
            )
        }
        item(key = "reset") {
            ActionListItem(
                // 一直可以按：按下后变成不可用的话，焦点会跳走
                onClick = onReset,
                modifier = Modifier
                    .padding(top = 16.dp)
                    .restorableFocus(focusMemory, key = "reset"),
                headlineContent = { Text(stringResource(R.string.remote_keys_reset)) },
                supportingContent = { Text(stringResource(R.string.remote_keys_reset_detail)) },
            )
        }
    }

    if (capturing) {
        KeyCaptureDialog(
            onCaptured = { keyCode ->
                capturing = false
                open(listOf(keyCode))
            },
            onDismiss = { capturing = false },
        )
    }
    choosing?.let { keys ->
        val key = keys.first()
        ChoicePanel(
            title = keyRowName(keys),
            options = listOf(false, true),
            isSelected = { false },
            label = { stringResource(if (it) R.string.remote_keys_long_press else R.string.remote_keys_press) },
            optionDetail = { longPress ->
                val action = (if (longPress) bindings.longPress[key] else bindings.press[key]) ?: RemoteAction.NONE
                remoteActionText(action, seekSeconds)
            },
            onSelect = { editing = KeyEdit(keys, longPress = it) },
            onDismiss = { choosing = null },
            description = stringResource(
                if (RemoteKeyBindings.isNavigation(key)) {
                    R.string.remote_keys_navigation_note
                } else {
                    R.string.remote_keys_other_note
                },
            ),
            showSelection = false,
        )
    }
    editing?.let { edit ->
        val key = edit.keys.first()
        val current = (if (edit.longPress) bindings.longPress[key] else bindings.press[key]) ?: RemoteAction.NONE
        val mode = stringResource(if (edit.longPress) R.string.remote_keys_long_press else R.string.remote_keys_press)
        val hasChoice = RemoteKeyBindings.hasLongPress(bindings.press[key])
        ChoicePanel(
            title = if (hasChoice) joinWithDot(listOf(keyRowName(edit.keys), mode)) else keyRowName(edit.keys),
            options = if (edit.longPress) {
                RemoteKeyBindings.longPressActionsFor(key)
            } else {
                RemoteKeyBindings.actionsFor(key)
            },
            isSelected = { it == current },
            label = { remoteActionText(it, seekSeconds) },
            optionDetail = { remoteActionDetail(it)?.let { res -> stringResource(res) } },
            // 选好后整个收起；按返回键回到选按一下还是长按
            onSelect = {
                if (edit.longPress) onSetLongPressAction(edit.keys, it) else onSetAction(edit.keys, it)
                choosing = null
            },
            onDismiss = {
                editing = null
                if (hasChoice) choosing = edit.keys
            },
            description = when {
                edit.longPress -> stringResource(R.string.remote_keys_long_press_note)
                hasChoice -> null
                RemoteKeyBindings.isNavigation(key) -> stringResource(R.string.remote_keys_navigation_note)
                else -> stringResource(R.string.remote_keys_other_note)
            },
        )
    }
}

/**
 * 等用户按下一个键。按下时记住，松开时才算选好：松开的那一下要是落到接着打开的操作面板上，确认键会直接选中一项。
 * 返回键取消；归系统管的键不收，提示一下。
 */
@Composable
private fun KeyCaptureDialog(onCaptured: (Int) -> Unit, onDismiss: () -> Unit) {
    var pressed by remember { mutableStateOf<Int?>(null) }
    var reserved by remember { mutableStateOf(false) }
    val title = stringResource(R.string.remote_keys_capture_title)
    val hint = stringResource(R.string.remote_keys_capture_hint)
    val notAllowed = stringResource(R.string.remote_keys_capture_reserved)
    KoiDialog(onDismissRequest = onDismiss) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            focus.tryRequestFocus()
        }
        Column(
            modifier = Modifier
                .announced(spokenList(title, hint))
                .spokenNow(notAllowed.takeIf { reserved })
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                .padding(horizontal = 40.dp, vertical = 32.dp)
                .focusRequester(focus)
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    val keyCode = native.keyCode
                    when {
                        keyCode == AndroidKeyEvent.KEYCODE_BACK || keyCode == AndroidKeyEvent.KEYCODE_ESCAPE -> false
                        RemoteKeyBindings.isReserved(keyCode) -> {
                            if (event.type == KeyEventType.KeyDown) reserved = true
                            // 音量键之类照样交给系统
                            false
                        }
                        event.type == KeyEventType.KeyDown -> {
                            if (native.repeatCount == 0) pressed = keyCode
                            true
                        }
                        event.type == KeyEventType.KeyUp -> {
                            if (pressed == keyCode) onCaptured(RemoteKeyBindings.canonical(keyCode))
                            true
                        }
                        else -> true
                    }
                }
                .focusable(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(
                text = if (reserved) notAllowed else hint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun keyRowName(keys: List<Int>): String = remoteKeyName(keys.map(RemoteKeyBindings::canonical))
