package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.KoiDialog

/**
 * 带数字盘的对话框，遥控器有数字键时也可以直接按。[entered] 显示已经输入的，下面是一行说明 [note]，
 * 出错时（[isError]）变红并念出来。
 *
 * 有 [confirm] 时，用数字键输入后焦点移到确认键，接着按确定就行；[startAtConfirm] 为 true 时打开就停在那里。
 */
@Composable
fun NumberDialog(
    title: String,
    note: String,
    isError: Boolean,
    onDigit: (Int) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    confirm: NumberPadConfirm? = null,
    startAtConfirm: Boolean = false,
    entered: @Composable () -> Unit,
) {
    KoiDialog(onDismissRequest = onDismiss) {
        val firstFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            (confirm?.focus?.takeIf { startAtConfirm } ?: firstFocus).tryRequestFocus()
        }
        Column(
            modifier = Modifier
                .widthIn(max = DialogMaxWidth)
                .announced(title)
                .spokenNow(note.takeIf { isError })
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                // 界面调到最大、标题又有两行时屏幕放不下：焦点移到最后一行时滚过去
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 40.dp, vertical = 24.dp)
                .onPreviewKeyEvent { event ->
                    val keyCode = event.nativeKeyEvent.keyCode
                    val digit = digitOf(keyCode)
                    if (digit == null && keyCode != AndroidKeyEvent.KEYCODE_DEL) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                        if (digit == null) onDelete() else onDigit(digit)
                        confirm?.focus?.tryRequestFocus()
                    }
                    true
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 对话框不在 Surface 里，文字颜色要自己给
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            entered()
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                // 一行和两行时数字盘的位置一样
                minLines = 2,
            )
            NumberPad(onDigit = onDigit, onDelete = onDelete, firstFocus = firstFocus, confirm = confirm)
        }
    }
}

/** 遥控器或键盘的数字键是几，不是数字键时为 null。 */
fun digitOf(keyCode: Int): Int? = when (keyCode) {
    in AndroidKeyEvent.KEYCODE_0..AndroidKeyEvent.KEYCODE_9 -> keyCode - AndroidKeyEvent.KEYCODE_0
    in AndroidKeyEvent.KEYCODE_NUMPAD_0..AndroidKeyEvent.KEYCODE_NUMPAD_9 -> keyCode - AndroidKeyEvent.KEYCODE_NUMPAD_0
    else -> null
}

private val DialogMaxWidth = 420.dp
