package io.github.gladtbam.koi.feature.settings

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.component.KoiTextField
import io.github.gladtbam.koi.core.model.PhoneField
import io.github.gladtbam.koi.core.ui.PhoneInputButton
import io.github.gladtbam.koi.core.ui.PromptDialog
import io.github.gladtbam.koi.core.ui.tryRequestFocus

/** 给 [name] 改名：账号、首页上自己加的行都用它。[placeholder] 是清空后显示的。 */
@Composable
internal fun RenameDialog(name: String, placeholder: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    TextDialog(
        title = stringResource(R.string.account_names_rename_title, name),
        label = stringResource(R.string.account_names_label),
        text = name,
        placeholder = placeholder,
        onSave = onSave,
        onDismiss = onDismiss,
    )
}

/** 输入一行字，[text] 是现在的，[description] 写在标题下面。 */
@Composable
internal fun TextDialog(
    title: String,
    label: String,
    text: String,
    placeholder: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    description: String? = null,
    phoneField: PhoneField = PhoneField.NAME,
) {
    val input = rememberTextFieldState(text)
    val save = remember { FocusRequester() }
    PromptDialog(spoken = title, onDismiss = onDismiss) { initialFocus ->
        Text(text = title, style = MaterialTheme.typography.headlineSmall)
        if (description != null) Text(text = description, style = MaterialTheme.typography.bodyMedium)
        KoiTextField(
            state = input,
            label = label,
            placeholder = placeholder,
            imeAction = ImeAction.Done,
            onImeAction = { onSave(input.text.toString()) },
            modifier = Modifier.focusRequester(initialFocus),
        )
        Spacer(Modifier.height(8.dp))
        // 从输入框按下键先到“保存”，不然会落到离输入框中间更近的“取消”上
        Row(modifier = Modifier.focusRestorer(save).focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = {
                onSave(input.text.toString())
            }, modifier = Modifier.focusRequester(save)) { Text(stringResource(R.string.account_names_save)) }
            OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.account_names_cancel)) }
            PhoneInputButton(
                form = { mapOf(phoneField to input.text.toString()) },
                onFilled = { filled ->
                    filled[phoneField]?.let(input::setTextAndPlaceCursorAtEnd)
                    save.tryRequestFocus()
                },
            )
        }
    }
}

/** 去掉两头的空格，最多留 [maxLength] 个字，不把一个表情从中间切开。 */
internal fun cleanName(name: String, maxLength: Int): String =
    name.trim().take(maxLength).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }.trim()
