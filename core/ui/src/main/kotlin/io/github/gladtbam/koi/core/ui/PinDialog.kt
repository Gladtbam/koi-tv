package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.launch

/**
 * 用方向键在数字盘上输入 PIN，遥控器有数字键时也可以直接按。输满 [length] 位自动提交，不用再按确认。
 *
 * [onPin] 返回 false 表示不对：清空已输入的，并显示 [errorText]。返回 true 后由调用方关掉对话框，或者换一个标题接着输下一遍。
 */
@Composable
fun PinDialog(
    title: String,
    errorText: String,
    length: Int,
    onPin: suspend (String) -> Boolean,
    onDismiss: () -> Unit,
    detail: String? = null,
) {
    var pin by remember { mutableStateOf("") }
    var rejected by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun add(digit: Int) {
        // 正在核对刚输满的那一次时不再接收
        if (pin.length >= length) return
        rejected = false
        pin += digit
        if (pin.length < length) return
        val entered = pin
        scope.launch {
            rejected = !onPin(entered)
            pin = ""
        }
    }

    fun delete() {
        if (pin.length < length) pin = pin.dropLast(1)
    }

    Dialog(onDismissRequest = onDismiss) {
        val firstFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            firstFocus.tryRequestFocus()
        }
        Column(
            modifier = Modifier
                .widthIn(max = DialogMaxWidth)
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                .padding(horizontal = 40.dp, vertical = 28.dp)
                .onPreviewKeyEvent { event ->
                    val keyCode = event.nativeKeyEvent.keyCode
                    val digit = digitOf(keyCode)
                    if (digit == null && keyCode != AndroidKeyEvent.KEYCODE_DEL) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                        if (digit == null) delete() else add(digit)
                    }
                    true
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 对话框不在 Surface 里，文字颜色要自己给
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            PinDots(entered = pin.length, length = length)
            // 说明和出错提示占同一个位置，出错时数字盘不会上下跳
            Text(
                text = if (rejected) errorText else detail.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = if (rejected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                minLines = 2,
                maxLines = 2,
            )
            Column(modifier = Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(KeyGap)) {
                for (row in 0..2) {
                    Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
                        for (digit in row * 3 + 1..row * 3 + 3) {
                            // 从正中间的 5 开始，到每个数字都只要一两下
                            PinKey(
                                label = "$digit",
                                onClick = { add(digit) },
                                modifier = if (digit == 5) Modifier.focusRequester(firstFocus) else Modifier,
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
                    Spacer(Modifier.width(KeyWidth))
                    PinKey(label = "0", onClick = { add(0) })
                    PinKey(label = stringResource(R.string.ui_pin_delete), onClick = ::delete, small = true)
                }
            }
        }
    }
}

/** 账号的 PIN 有几位。 */
const val PIN_LENGTH = 4

/** 进入有 PIN 的账号 [userName] 前输入 PIN，选账号页和设置页共用。 */
@Composable
fun EnterPinDialog(userName: String, onPin: suspend (String) -> Boolean, onDismiss: () -> Unit) {
    PinDialog(
        title = stringResource(R.string.ui_pin_title, userName),
        errorText = stringResource(R.string.ui_pin_wrong),
        length = PIN_LENGTH,
        onPin = onPin,
        onDismiss = onDismiss,
    )
}

/** 输入了几位就填几个点，不显示数字。 */
@Composable
private fun PinDots(entered: Int, length: Int) {
    val description = pluralStringResource(R.plurals.ui_pin_entered, entered, entered)
    Row(
        modifier = Modifier.semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        repeat(length) { index ->
            val color = MaterialTheme.colorScheme.onSurface
            Box(
                Modifier
                    .size(14.dp)
                    .then(
                        if (index < entered) Modifier.background(color, CircleShape) else Modifier.border(1.5.dp, color, CircleShape),
                    ),
            )
        }
    }
}

@Composable
private fun PinKey(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, small: Boolean = false) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(KeyWidth, KeyHeight),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
    ) {
        Box(modifier = Modifier.size(KeyWidth, KeyHeight), contentAlignment = Alignment.Center) {
            Text(text = label, style = if (small) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleLarge, maxLines = 1)
        }
    }
}

private fun digitOf(keyCode: Int): Int? = when (keyCode) {
    in AndroidKeyEvent.KEYCODE_0..AndroidKeyEvent.KEYCODE_9 -> keyCode - AndroidKeyEvent.KEYCODE_0
    in AndroidKeyEvent.KEYCODE_NUMPAD_0..AndroidKeyEvent.KEYCODE_NUMPAD_9 -> keyCode - AndroidKeyEvent.KEYCODE_NUMPAD_0
    else -> null
}

private val DialogMaxWidth = 420.dp
private val KeyWidth = 80.dp
private val KeyHeight = 48.dp
private val KeyGap = 8.dp
