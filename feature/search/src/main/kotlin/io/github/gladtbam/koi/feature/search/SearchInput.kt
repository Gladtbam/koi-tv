package io.github.gladtbam.koi.feature.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.designsystem.component.KoiTextField
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.LetterKeyboard
import io.github.gladtbam.koi.core.ui.letterKeyboardWidth
import io.github.gladtbam.koi.core.ui.press
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.spokenNow

/** 搜索页的左边：输入框、语音按钮和 Koi 自己的键盘。[modifier] 放在留白里面。 */
@Composable
internal fun SearchInput(
    textState: TextFieldState,
    label: String,
    focusMemory: FocusMemory,
    onSubmit: () -> Unit,
    onVoiceSearch: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = Modifier
            .padding(start = KoiDimens.SafeAreaHorizontal, top = KoiDimens.SafeAreaVertical)
            .width(letterKeyboardWidth())
            .then(modifier),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            // 按钮和输入框的框对齐，不和上面的标题对齐
            verticalAlignment = Alignment.Bottom,
        ) {
            KoiTextField(
                state = textState,
                label = label,
                placeholder = stringResource(R.string.search_placeholder),
                imeAction = ImeAction.Search,
                onImeAction = onSubmit,
                modifier = Modifier
                    .weight(1f)
                    .restorableFocus(focusMemory, key = FIELD_KEY),
            )
            if (onVoiceSearch != null) {
                VoiceButton(
                    onClick = onVoiceSearch,
                    modifier = Modifier.restorableFocus(focusMemory, key = VOICE_KEY),
                )
            }
        }
        LetterKeyboard(onKey = textState::press, focusMemory = focusMemory)
        SpokenQuery(textState)
    }
}

/** 焦点在键盘上，读屏不念输入框里的字：每按一个键念一遍输入的内容。单独一个函数，打字时不用重组整个页面。 */
@Composable
private fun SpokenQuery(textState: TextFieldState) {
    Spacer(Modifier.spokenNow(textState.text.toString().ifEmpty { null }))
}
