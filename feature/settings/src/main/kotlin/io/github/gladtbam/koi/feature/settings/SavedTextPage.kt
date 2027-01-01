package io.github.gladtbam.koi.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.component.KoiTextField
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.PhoneField
import io.github.gladtbam.koi.core.ui.PhoneInputButton
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.SettingsListPage
import io.github.gladtbam.koi.core.ui.focusLine
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.tryRequestFocus

/** [SavedTextPage] 上固定的文字。 */
internal data class SavedTextLabels(
    val title: String,
    val intro: String,
    val label: String,
    val placeholder: String,
    val save: String,
    val remove: String,
)

/** 上一次保存、清除的结果。[attempt] 是第几次操作：连着两次一样时，读屏也要再念。 */
internal data class SavedTextResult(val text: String, val failed: Boolean, val attempt: Int = 0)

/**
 * 只填一样东西的设置页：一个输入框、“保存”“清除”和“用手机输入”，下面是结果。加密 DNS、下载镜像和唤醒服务器都用它。
 *
 * [saved] 是保存着的，没填过时为 null。[ready] 为 false 时页面的内容还没读好，先不放焦点。
 */
@Composable
internal fun SavedTextPage(
    labels: SavedTextLabels,
    saved: String?,
    result: SavedTextResult?,
    onSave: (String) -> Unit,
    onRemove: () -> Unit,
    phoneField: PhoneField,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Uri,
    ready: Boolean = true,
) {
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, ready)
    val saveButton = remember { FocusRequester() }
    val input = rememberTextFieldState()
    // 保存后换成统一的写法，清除后清空
    LaunchedEffect(saved) {
        saved?.let { input.setTextAndPlaceCursorAtEnd(it) } ?: input.clearText()
    }

    SettingsListPage(title = labels.title, intro = labels.intro, focusMemory = focusMemory, modifier = modifier) {
        item(key = "input") {
            KoiTextField(
                state = input,
                label = labels.label,
                placeholder = labels.placeholder,
                keyboardType = keyboardType,
                imeAction = ImeAction.Done,
                onImeAction = { onSave(input.text.toString()) },
                modifier = Modifier
                    .padding(top = 8.dp)
                    .restorableFocus(focusMemory, key = "input", isDefault = true),
            )
        }
        item(key = "actions") {
            Row(Modifier.focusLine(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { onSave(input.text.toString()) }, modifier = Modifier.focusRequester(saveButton)) {
                    Text(labels.save)
                }
                if (saved != null) {
                    // 清除后这个按钮会消失，先把焦点交给“保存”
                    OutlinedButton(
                        onClick = {
                            saveButton.tryRequestFocus()
                            onRemove()
                        },
                    ) { Text(labels.remove) }
                }
                PhoneInputButton(
                    form = { mapOf(phoneField to input.text.toString()) },
                    onFilled = { filled ->
                        filled[phoneField]?.let(input::setTextAndPlaceCursorAtEnd)
                        saveButton.tryRequestFocus()
                    },
                )
            }
        }
        result?.let {
            item(key = "result/${it.attempt}") {
                Text(
                    text = it.text,
                    modifier = Modifier.spokenNow(it.text),
                    style = MaterialTheme.typography.bodyLarge,
                    color = with(MaterialTheme.colorScheme) { if (it.failed) error else onSurfaceVariant },
                )
            }
        }
    }
}

@Preview(device = "id:tv_1080p")
@Composable
private fun SavedTextPreview() {
    KoiTheme {
        SavedTextPage(
            labels = SavedTextLabels(
                title = "加密 DNS",
                intro = "电视解析不到服务器的域名时，用这里填的。",
                label = "地址",
                placeholder = "例如 dns.example.com",
                save = "保存",
                remove = "清除",
            ),
            saved = "https://dns.example.com/dns-query",
            result = SavedTextResult("可以使用", failed = false),
            onSave = {},
            onRemove = {},
            phoneField = PhoneField.DNS_ADDRESS,
        )
    }
}
