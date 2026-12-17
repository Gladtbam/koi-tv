package io.github.gladtbam.koi.core.designsystem.component

import android.view.InputDevice
import android.view.KeyEvent as NativeKeyEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme

private val FieldShape = RoundedCornerShape(8.dp)
private val EnterKeys = setOf(Key.Enter, Key.NumPadEnter)

/**
 * 遥控器的确认键：方向键中间的确认键，或者有的遥控器发的回车键。
 * 实体键盘和输入法发来的回车不算，交给输入框当作键盘上的完成、搜索键处理。
 */
private fun KeyEvent.isRemoteConfirm(): Boolean = when (key) {
    Key.DirectionCenter -> true
    in EnterKeys -> {
        val native = nativeKeyEvent
        val fromSoftKeyboard = native.flags and NativeKeyEvent.FLAG_SOFT_KEYBOARD != 0
        val fromFullKeyboard = native.device?.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
        !fromSoftKeyboard && !fromFullKeyboard
    }
    else -> false
}

/**
 * 适合遥控器操作的单行输入框。
 *
 * 焦点移进来时不弹键盘，按确认键才弹，免得用方向键经过时键盘反复弹出。
 * [onImeAction] 为空时，键盘上的“下一项”按默认行为把焦点移到下一个控件；
 * 不为空时执行完它就收起键盘。
 */
@Composable
fun KoiTextField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    secure: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onImeAction: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val keyboard = rememberSoftKeyboard()
    val colors = MaterialTheme.colorScheme
    val textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface)

    val keyboardOptions = KeyboardOptions(
        keyboardType = if (secure) KeyboardType.Password else keyboardType,
        imeAction = imeAction,
        autoCorrectEnabled = false,
        showKeyboardOnFocus = false,
    )
    val actionHandler = onImeAction?.let { action ->
        KeyboardActionHandler {
            action()
            keyboard.hide()
        }
    }
    val decorator = TextFieldDecorator { innerTextField ->
        Box {
            if (placeholder != null && state.text.isEmpty()) {
                Text(text = placeholder, style = textStyle, color = colors.onSurfaceVariant)
            }
            innerTextField()
        }
    }
    val fieldModifier = Modifier
        .fillMaxWidth()
        .onPreviewKeyEvent { event ->
            if (!event.isRemoteConfirm()) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyUp) keyboard.show()
            true
        }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surfaceVariant, FieldShape)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) colors.onSurface else colors.border,
                    shape = FieldShape,
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            if (secure) {
                BasicSecureTextField(
                    state = state,
                    modifier = fieldModifier,
                    textStyle = textStyle,
                    keyboardOptions = keyboardOptions,
                    onKeyboardAction = actionHandler,
                    interactionSource = interactionSource,
                    cursorBrush = SolidColor(colors.primary),
                    decorator = decorator,
                )
            } else {
                BasicTextField(
                    state = state,
                    modifier = fieldModifier,
                    textStyle = textStyle,
                    keyboardOptions = keyboardOptions,
                    onKeyboardAction = actionHandler,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    interactionSource = interactionSource,
                    cursorBrush = SolidColor(colors.primary),
                    decorator = decorator,
                )
            }
        }
    }
}

/**
 * 直接通过系统的输入法服务弹出、收起键盘。
 *
 * BasicTextField(TextFieldState) 的输入会话不经过 LocalSoftwareKeyboardController，
 * 调它的 show() 什么也不会发生（点按输入框能弹出，是输入框自己重开了会话）。
 * 输入框获得焦点时输入会话已经连到这个 View 上，这里请求显示的就是它的键盘。
 */
private class SoftKeyboard(private val view: View) {
    private val inputMethodManager = view.context.getSystemService(InputMethodManager::class.java)

    fun show() {
        inputMethodManager?.showSoftInput(view, 0)
    }

    fun hide() {
        inputMethodManager?.hideSoftInputFromWindow(view.windowToken, 0)
    }
}

@Composable
private fun rememberSoftKeyboard(): SoftKeyboard {
    val view = LocalView.current
    return remember(view) { SoftKeyboard(view) }
}

@Preview(device = "id:tv_1080p")
@Composable
private fun KoiTextFieldPreview() {
    KoiTheme {
        Surface {
            Column(modifier = Modifier.padding(48.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                KoiTextField(state = rememberTextFieldState(), label = "服务器地址", placeholder = "例如 192.168.1.10:8096")
                KoiTextField(state = rememberTextFieldState("secret"), label = "密码", secure = true)
            }
        }
    }
}
