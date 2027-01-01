package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.designsystem.component.KoiTextField
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.HeaderProblem
import io.github.gladtbam.koi.core.model.HeaderRules
import io.github.gladtbam.koi.core.model.PhoneField

data class CustomHeadersUiState(
    /** 填好的请求头的名称，还没读出来时为 null。值等同于密码，存下以后不再拿到界面上来。 */
    val names: List<String>? = null,
    /** 上一次操作的结果；还没有操作过时为 null。 */
    val result: HeaderEdit? = null,
)

/** 添加、删除一个请求头的结果。不是 data class：连着两次一样的结果也是两次，读屏要各念一遍。 */
sealed interface HeaderEdit {
    class Added(val name: String) : HeaderEdit
    class Removed(val name: String) : HeaderEdit
    class Refused(val problem: HeaderProblem) : HeaderEdit
}

/**
 * 自定义请求头的列表：按下一个，从右侧选删除；下面可以添加。添加服务器时和设置里都用它，
 * [intro] 说明会发给谁。
 */
@Composable
fun CustomHeadersPage(
    intro: String,
    state: CustomHeadersUiState,
    onAdd: (name: String, value: String) -> Unit,
    onRemove: (name: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    RefuseRemoteInput()
    val names = state.names
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, names != null)
    val focusManager = LocalFocusManager.current
    var editing by remember { mutableStateOf<String?>(null) }
    val name = rememberTextFieldState()
    // 不用 rememberTextFieldState：它会把内容随页面的状态交给系统保存，值等同于密码
    val value = remember { TextFieldState() }
    LaunchedEffect(state.result) {
        if (state.result is HeaderEdit.Added) {
            name.clearText()
            value.clearText()
        }
    }
    val add = { onAdd(name.text.toString(), value.text.toString()) }
    val addButton = remember { FocusRequester() }

    val title = stringResource(R.string.ui_headers_title)
    Surface(modifier = modifier.fillMaxSize().announced(title)) {
        Column(
            modifier = Modifier.padding(
                start = KoiDimens.SafeAreaHorizontal,
                end = KoiDimens.SafeAreaHorizontal,
                top = KoiDimens.SafeAreaVertical,
            ),
        ) {
            Text(text = title, style = MaterialTheme.typography.headlineMedium)
            // 删除上面的一行时，结果可能在屏幕外，读屏也要念，所以不放在列表里
            state.result?.let { key(it) { Spacer(Modifier.spokenNow(it.text())) } }
            Text(
                text = intro,
                modifier = Modifier.padding(vertical = 4.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxHeight()
                    .focusMemoryContainer(focusMemory),
                contentPadding = PaddingValues(top = 8.dp, bottom = KoiDimens.SafeAreaVertical),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (names == null) return@LazyColumn
                items(names, key = { "header/$it" }) { header ->
                    ActionListItem(
                        onClick = { editing = header },
                        modifier = Modifier.restorableFocus(
                            focusMemory,
                            key = "header/$header",
                            isDefault = header == names.first(),
                        ),
                        headlineContent = { Text(header, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(stringResource(R.string.ui_headers_value_hidden)) },
                    )
                }
                item(key = "name") {
                    KoiTextField(
                        state = name,
                        label = stringResource(R.string.ui_headers_name),
                        placeholder = stringResource(R.string.ui_headers_name_placeholder),
                        keyboardType = KeyboardType.Ascii,
                        modifier = Modifier.padding(top = 8.dp).restorableFocus(
                            focusMemory,
                            key = "name",
                            isDefault = names.isEmpty(),
                        ),
                    )
                }
                item(key = "value") {
                    KoiTextField(
                        state = value,
                        label = stringResource(R.string.ui_headers_value),
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Done,
                        onImeAction = add,
                        modifier = Modifier.restorableFocus(focusMemory, key = "value"),
                    )
                }
                item(key = "add") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.focusLine(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                onClick = add,
                                modifier = Modifier.focusRequester(addButton).restorableFocus(focusMemory, key = "add"),
                            ) {
                                Text(stringResource(R.string.ui_headers_add))
                            }
                            PhoneInputButton(
                                form = {
                                    mapOf(PhoneField.HEADER_NAME to name.text.toString(), PhoneField.HEADER_VALUE to "")
                                },
                                onFilled = { filled ->
                                    filled[PhoneField.HEADER_NAME]?.let(name::setTextAndPlaceCursorAtEnd)
                                    filled[PhoneField.HEADER_VALUE]?.let(value::setTextAndPlaceCursorAtEnd)
                                    addButton.tryRequestFocus()
                                },
                            )
                        }
                        // 和按钮放在同一项里：单独一项时，界面调大后它在屏幕外，列表根本不会排它
                        state.result?.let { ResultText(it) }
                    }
                }
            }
        }
    }

    editing?.let { header ->
        ChoicePanel(
            title = header,
            options = listOf(Unit),
            isSelected = { false },
            label = { stringResource(R.string.ui_headers_remove) },
            onSelect = {
                // 删掉后这一行会消失，先把焦点移到相邻的一行，或者下面的输入框
                focusManager.moveFocus(if (header == names?.first()) FocusDirection.Down else FocusDirection.Up)
                onRemove(header)
            },
            onDismiss = { editing = null },
            showSelection = false,
        )
    }
}

@Composable
private fun ResultText(result: HeaderEdit) {
    val shown = remember { BringIntoViewRequester() }
    // 删除后焦点在上面的列表里，滚下来反而看不到它
    LaunchedEffect(result) { if (result !is HeaderEdit.Removed) shown.bringIntoView() }
    Text(
        text = result.text(),
        modifier = Modifier.bringIntoViewRequester(shown),
        style = MaterialTheme.typography.bodyLarge,
        color = if (result is HeaderEdit.Refused) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
}

@Composable
private fun HeaderEdit.text(): String = when (this) {
    is HeaderEdit.Added -> stringResource(R.string.ui_headers_added, name)
    is HeaderEdit.Removed -> stringResource(R.string.ui_headers_removed, name)
    is HeaderEdit.Refused -> when (problem) {
        HeaderProblem.INCOMPLETE -> stringResource(R.string.ui_headers_error_incomplete)
        HeaderProblem.INVALID_NAME -> stringResource(R.string.ui_headers_error_name)
        HeaderProblem.RESERVED_NAME -> stringResource(R.string.ui_headers_error_reserved)
        HeaderProblem.AUTHORIZATION_ON_JELLYFIN -> stringResource(R.string.ui_headers_error_authorization)
        HeaderProblem.INVALID_VALUE -> stringResource(R.string.ui_headers_error_value)
        HeaderProblem.TOO_MANY -> stringResource(R.string.ui_headers_error_too_many, HeaderRules.MAX_HEADERS)
    }
}

@Preview(device = "id:tv_1080p")
@Composable
private fun CustomHeadersPreview() {
    KoiTheme {
        CustomHeadersPage(
            intro = "服务器前面的反向代理要求特定请求头时填写。",
            state = CustomHeadersUiState(
                names = listOf("CF-Access-Client-Id", "CF-Access-Client-Secret"),
                result = HeaderEdit.Refused(HeaderProblem.INCOMPLETE),
            ),
            onAdd = { _, _ -> },
            onRemove = {},
        )
    }
}
