package io.github.gladtbam.koi.feature.settings.keys

import android.view.KeyEvent as AndroidKeyEvent
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.RemoteAction
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.ContentMaxWidth
import io.github.gladtbam.koi.feature.settings.R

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
    val bindings = remember(overrides, longPressOverrides) { RemoteKeyBindings.resolveAll(overrides, longPressOverrides) }
    fun open(keys: List<Int>) {
        if (RemoteKeyBindings.hasLongPress(bindings.press[keys.first()])) {
            choosing = keys
        } else {
            editing = KeyEdit(keys, longPress = false)
        }
    }

    Surface(modifier = modifier.fillMaxSize().announced(stringResource(R.string.remote_keys_title))) {
        // 标题和说明不跟着列表滚动
        Column(
            modifier = Modifier.padding(
                start = KoiDimens.SafeAreaHorizontal,
                end = KoiDimens.SafeAreaHorizontal,
                top = KoiDimens.SafeAreaVertical,
            ),
        ) {
            Text(text = stringResource(R.string.remote_keys_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                text = stringResource(R.string.remote_keys_intro),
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
                    .focusMemoryContainer(focusMemory)
                    .focusRestorer(),
                contentPadding = PaddingValues(top = 8.dp, bottom = KoiDimens.SafeAreaVertical),
                verticalArrangement = Arrangement.spacedBy(8.dp),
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
                            { Text(stringResource(R.string.remote_keys_long_press_value, actionText(it, seekSeconds))) }
                        },
                        trailingContent = { Text(actionText(row.action, seekSeconds)) },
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
                actionText(action, seekSeconds)
            },
            onSelect = { editing = KeyEdit(keys, longPress = it) },
            onDismiss = { choosing = null },
            description = stringResource(
                if (RemoteKeyBindings.isNavigation(key)) R.string.remote_keys_navigation_note else R.string.remote_keys_other_note,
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
            options = if (edit.longPress) RemoteKeyBindings.longPressActionsFor(key) else RemoteKeyBindings.actionsFor(key),
            isSelected = { it == current },
            label = { actionText(it, seekSeconds) },
            optionDetail = { actionDetail(it)?.let { res -> stringResource(res) } },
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
    Dialog(onDismissRequest = onDismiss) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            focus.tryRequestFocus()
        }
        Column(
            modifier = Modifier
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
            Text(stringResource(R.string.remote_keys_capture_title), style = MaterialTheme.typography.titleLarge)
            Text(
                text = stringResource(if (reserved) R.string.remote_keys_capture_reserved else R.string.remote_keys_capture_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun keyRowName(keys: List<Int>): String =
    if (keys.size > 1) stringResource(R.string.remote_key_digits) else keyName(keys.first())

@Composable
private fun keyName(keyCode: Int): String {
    RemoteKeyBindings.digit(keyCode)?.let { return stringResource(R.string.remote_key_digit, it) }
    val res = when (keyCode) {
        AndroidKeyEvent.KEYCODE_DPAD_CENTER -> R.string.remote_key_ok
        AndroidKeyEvent.KEYCODE_DPAD_UP -> R.string.remote_key_up
        AndroidKeyEvent.KEYCODE_DPAD_DOWN -> R.string.remote_key_down
        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> R.string.remote_key_left
        AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> R.string.remote_key_right
        AndroidKeyEvent.KEYCODE_CHANNEL_UP -> R.string.remote_key_channel_up
        AndroidKeyEvent.KEYCODE_CHANNEL_DOWN -> R.string.remote_key_channel_down
        AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> R.string.remote_key_play_pause
        AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> R.string.remote_key_play
        AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> R.string.remote_key_pause
        AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> R.string.remote_key_rewind
        AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> R.string.remote_key_fast_forward
        AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS -> R.string.remote_key_previous
        AndroidKeyEvent.KEYCODE_MEDIA_NEXT -> R.string.remote_key_next
        AndroidKeyEvent.KEYCODE_MEDIA_STOP -> R.string.remote_key_stop
        AndroidKeyEvent.KEYCODE_INFO -> R.string.remote_key_info
        AndroidKeyEvent.KEYCODE_MENU -> R.string.remote_key_menu
        AndroidKeyEvent.KEYCODE_PROG_RED -> R.string.remote_key_red
        AndroidKeyEvent.KEYCODE_PROG_GREEN -> R.string.remote_key_green
        AndroidKeyEvent.KEYCODE_PROG_YELLOW -> R.string.remote_key_yellow
        AndroidKeyEvent.KEYCODE_PROG_BLUE -> R.string.remote_key_blue
        AndroidKeyEvent.KEYCODE_CAPTIONS -> R.string.remote_key_captions
        AndroidKeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> R.string.remote_key_audio_track
        AndroidKeyEvent.KEYCODE_GUIDE -> R.string.remote_key_guide
        AndroidKeyEvent.KEYCODE_SETTINGS -> R.string.remote_key_settings
        AndroidKeyEvent.KEYCODE_BOOKMARK -> R.string.remote_key_bookmark
        AndroidKeyEvent.KEYCODE_LAST_CHANNEL -> R.string.remote_key_last_channel
        AndroidKeyEvent.KEYCODE_MEDIA_RECORD -> R.string.remote_key_record
        else -> null
    }
    return if (res != null) {
        stringResource(res)
    } else {
        stringResource(R.string.remote_key_other, AndroidKeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_"))
    }
}

@StringRes
private fun actionLabel(action: RemoteAction): Int = when (action) {
    RemoteAction.PLAY_PAUSE -> R.string.remote_action_play_pause
    RemoteAction.PLAY -> R.string.remote_action_play
    RemoteAction.PAUSE -> R.string.remote_action_pause
    RemoteAction.SCRUB_BACK -> R.string.remote_action_scrub_back
    RemoteAction.SCRUB_FORWARD -> R.string.remote_action_scrub_forward
    RemoteAction.SEEK_BACK -> R.string.remote_action_seek_back
    RemoteAction.SEEK_FORWARD -> R.string.remote_action_seek_forward
    RemoteAction.PREVIOUS_CHAPTER -> R.string.remote_action_previous_chapter
    RemoteAction.NEXT_CHAPTER -> R.string.remote_action_next_chapter
    RemoteAction.CHAPTER_OR_BIG_STEP_BACK -> R.string.remote_action_chapter_or_big_step_back
    RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD -> R.string.remote_action_chapter_or_big_step_forward
    RemoteAction.JUMP_BY_DIGIT -> R.string.remote_action_jump_by_digit
    RemoteAction.JUMP_TO_TIME -> R.string.remote_action_jump_to_time
    RemoteAction.PREVIOUS_EPISODE -> R.string.remote_action_previous_episode
    RemoteAction.NEXT_EPISODE -> R.string.remote_action_next_episode
    RemoteAction.SHOW_CONTROLS -> R.string.remote_action_show_controls
    RemoteAction.SUBTITLE_PANEL -> R.string.remote_action_subtitle_panel
    RemoteAction.AUDIO_PANEL -> R.string.remote_action_audio_panel
    RemoteAction.QUALITY_PANEL -> R.string.remote_action_quality_panel
    RemoteAction.SPEED_PANEL -> R.string.remote_action_speed_panel
    RemoteAction.PICTURE_SIZE_PANEL -> R.string.remote_action_picture_panel
    RemoteAction.SLEEP_TIMER_PANEL -> R.string.remote_action_sleep_timer_panel
    RemoteAction.TOGGLE_NIGHT_MODE -> R.string.remote_action_toggle_night_mode
    RemoteAction.CHAPTER_PANEL -> R.string.remote_action_chapter_panel
    RemoteAction.PLAYBACK_INFO -> R.string.remote_action_playback_info
    RemoteAction.NEXT_SUBTITLE -> R.string.remote_action_next_subtitle
    RemoteAction.NEXT_AUDIO -> R.string.remote_action_next_audio
    RemoteAction.SUBTITLE_EARLIER -> R.string.remote_action_subtitle_earlier
    RemoteAction.SUBTITLE_LATER -> R.string.remote_action_subtitle_later
    RemoteAction.PREVIOUS_SUBTITLE_LINE -> R.string.remote_action_previous_subtitle_line
    RemoteAction.NEXT_SUBTITLE_LINE -> R.string.remote_action_next_subtitle_line
    RemoteAction.EXIT -> R.string.remote_action_exit
    RemoteAction.NONE -> R.string.remote_action_none
}

/** 操作的名字，后退、前进写上设置里选的秒数。 */
@Composable
private fun actionText(action: RemoteAction, seekSeconds: SeekSeconds): String = when (action) {
    RemoteAction.SEEK_BACK -> stringResource(R.string.remote_action_seek_back, seekSeconds.back.toString())
    RemoteAction.SEEK_FORWARD -> stringResource(R.string.remote_action_seek_forward, seekSeconds.forward.toString())
    else -> stringResource(actionLabel(action))
}

/** 操作名字下面的一行说明；不用说明的为 null。 */
@StringRes
private fun actionDetail(action: RemoteAction): Int? = when (action) {
    RemoteAction.CHAPTER_OR_BIG_STEP_BACK, RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD -> R.string.remote_action_big_step_detail
    RemoteAction.PREVIOUS_SUBTITLE_LINE -> R.string.remote_action_previous_subtitle_line_detail
    else -> null
}
