package io.github.gladtbam.koi.core.designsystem.component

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
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme

private val FieldShape = RoundedCornerShape(8.dp)
private val ConfirmKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

/**
 * 适合遥控器操作的单行输入框。
 *
 * 焦点移进来时不弹键盘，按确认键才弹，免得用方向键经过时键盘反复弹出。
 * [onImeAction] 为空时，键盘上的“下一项”按默认行为把焦点移到下一个控件。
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
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    val textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface)

    val keyboardOptions = KeyboardOptions(
        keyboardType = if (secure) KeyboardType.Password else keyboardType,
        imeAction = imeAction,
        autoCorrectEnabled = false,
        showKeyboardOnFocus = false,
    )
    val actionHandler = onImeAction?.let { action -> KeyboardActionHandler { action() } }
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
            if (event.key !in ConfirmKeys) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyUp) keyboard?.show()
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
