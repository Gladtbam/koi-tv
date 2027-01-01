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
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.designsystem.component.KoiTextField
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.PhoneField
import io.github.gladtbam.koi.core.model.ProxyType
import io.github.gladtbam.koi.core.model.ServerProxy

/** 存着的代理，不带密码：存下以后不再拿到界面上来。 */
data class SavedProxy(val type: ProxyType, val address: String, val user: String, val hasPassword: Boolean)

fun ServerProxy.toSaved() = SavedProxy(type, address, user, password.isNotEmpty())

data class ProxyUiState(
    /** 存着的代理；没有时为 null。 */
    val saved: SavedProxy? = null,
    /** [saved] 读出来了。 */
    val loaded: Boolean = false,
    /** 上一次操作的结果；还没有操作过时为 null。 */
    val result: ProxyEdit? = null,
)

/** 用户在页面上填的内容，还没检查。 */
class ProxyInput(val type: ProxyType, val address: String, val user: String, val password: String) {
    /**
     * 写得不对时为 null。没填密码、主机和用户名都没变时，沿用 [current] 的。
     * 用户名还是页面上原来就有的那个、又粘贴了带登录信息的整条地址时，用粘贴的。
     */
    fun toProxy(current: ServerProxy?): ServerProxy? {
        val untouched = current != null && password.isEmpty() && user.trim() == current.user
        val pasted = if (untouched) {
            ServerProxy.parse(type, address, user = "", password = "")?.takeIf { it.user.isNotEmpty() }
        } else {
            null
        }
        val proxy = pasted ?: ServerProxy.parse(type, address, user, password) ?: return null
        val keepsPassword = proxy.password.isEmpty() && current != null &&
            proxy.user.isNotEmpty() && proxy.user == current.user && proxy.host.equals(current.host, ignoreCase = true)
        return if (keepsPassword) proxy.copy(password = current.password) else proxy
    }
}

/** 保存、清除代理的结果。不是 enum：连着两次一样的结果也是两次，读屏要各念一遍。 */
class ProxyEdit(val kind: Kind) {
    enum class Kind {
        INVALID,

        /** 存下了，不去试（还不知道是哪台服务器）。 */
        SAVED,

        /** 存下了，正在通过它连服务器。 */
        TESTING,
        CONNECTED,
        UNREACHABLE,
        REMOVED,
    }
}

/** 服务器用的代理。添加服务器时和设置里都用它，[intro] 说明用在哪里。 */
@Composable
fun ProxyPage(
    intro: String,
    state: ProxyUiState,
    onSave: (ProxyInput) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    RefuseRemoteInput()
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, state.loaded)
    val saveButton = remember { FocusRequester() }
    var type by rememberSaveable { mutableStateOf(ProxyType.HTTP) }
    // 不用 rememberTextFieldState：它会把内容随页面的状态交给系统保存，地址里也可能粘贴了密码
    val address = remember { TextFieldState() }
    val user = remember { TextFieldState() }
    val password = remember { TextFieldState() }
    fun showSaved() {
        state.saved?.let { type = it.type }
        address.setTextAndPlaceCursorAtEnd(state.saved?.address.orEmpty())
        user.setTextAndPlaceCursorAtEnd(state.saved?.user.orEmpty())
        password.clearText()
    }
    // 保存后换成实际存下的，清除后清空
    LaunchedEffect(state.saved, state.loaded) { if (state.loaded) showSaved() }
    // 只换了密码时存下的看起来没有变，粘贴的地址里的密码也不能留在页面上
    LaunchedEffect(state.result) {
        if (state.result?.kind == ProxyEdit.Kind.SAVED || state.result?.kind == ProxyEdit.Kind.TESTING) showSaved()
    }
    val save = { onSave(ProxyInput(type, address.text.toString(), user.text.toString(), password.text.toString())) }

    val title = stringResource(R.string.ui_proxy_title)
    Surface(modifier = modifier.fillMaxSize().announced(title)) {
        Column(
            modifier = Modifier.padding(
                start = KoiDimens.SafeAreaHorizontal,
                end = KoiDimens.SafeAreaHorizontal,
                top = KoiDimens.SafeAreaVertical,
            ),
        ) {
            Text(text = title, style = MaterialTheme.typography.headlineMedium)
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
                if (!state.loaded) return@LazyColumn
                item(key = "type") {
                    ChoiceSettingRow(
                        title = stringResource(R.string.ui_proxy_type),
                        value = type.label,
                        options = ProxyType.entries,
                        isSelected = { it == type },
                        label = { it.label },
                        onSelect = { type = it },
                        modifier = Modifier.restorableFocus(focusMemory, key = "type", isDefault = true),
                    )
                }
                item(key = "address") {
                    KoiTextField(
                        state = address,
                        label = stringResource(R.string.ui_proxy_address),
                        placeholder = stringResource(R.string.ui_proxy_address_placeholder),
                        keyboardType = KeyboardType.Uri,
                        modifier = Modifier.padding(top = 8.dp).restorableFocus(focusMemory, key = "address"),
                    )
                }
                item(key = "user") {
                    KoiTextField(
                        state = user,
                        label = stringResource(R.string.ui_proxy_user),
                        placeholder = stringResource(R.string.ui_proxy_optional),
                        modifier = Modifier.restorableFocus(focusMemory, key = "user"),
                    )
                }
                item(key = "password") {
                    KoiTextField(
                        state = password,
                        label = stringResource(R.string.ui_proxy_password),
                        placeholder = stringResource(
                            if (state.saved?.hasPassword == true) {
                                R.string.ui_proxy_password_kept
                            } else {
                                R.string.ui_proxy_optional
                            },
                        ),
                        secure = true,
                        imeAction = ImeAction.Done,
                        onImeAction = save,
                        modifier = Modifier.restorableFocus(focusMemory, key = "password"),
                    )
                }
                item(key = "actions") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.focusLine(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                onClick = save,
                                modifier = Modifier.focusRequester(saveButton).restorableFocus(
                                    focusMemory,
                                    key = "save",
                                ),
                            ) {
                                Text(stringResource(R.string.ui_proxy_save))
                            }
                            if (state.saved != null) {
                                // 清除后这个按钮会消失，先把焦点交给“保存”
                                OutlinedButton(
                                    onClick = {
                                        saveButton.tryRequestFocus()
                                        onRemove()
                                    },
                                ) { Text(stringResource(R.string.ui_proxy_remove)) }
                            }
                            PhoneInputButton(
                                form = {
                                    mapOf(
                                        PhoneField.PROXY_ADDRESS to "",
                                        PhoneField.PROXY_USER to user.text.toString(),
                                        PhoneField.PROXY_PASSWORD to "",
                                    )
                                },
                                onFilled = { filled ->
                                    filled[PhoneField.PROXY_ADDRESS]?.let(address::setTextAndPlaceCursorAtEnd)
                                    filled[PhoneField.PROXY_USER]?.let(user::setTextAndPlaceCursorAtEnd)
                                    filled[PhoneField.PROXY_PASSWORD]?.let(password::setTextAndPlaceCursorAtEnd)
                                    saveButton.tryRequestFocus()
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
}

@Composable
private fun ResultText(result: ProxyEdit) {
    val shown = remember { BringIntoViewRequester() }
    LaunchedEffect(result) { shown.bringIntoView() }
    val failed = result.kind == ProxyEdit.Kind.INVALID || result.kind == ProxyEdit.Kind.UNREACHABLE
    Text(
        text = result.text(),
        modifier = Modifier.bringIntoViewRequester(shown),
        style = MaterialTheme.typography.bodyLarge,
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ProxyEdit.text(): String = stringResource(
    when (kind) {
        ProxyEdit.Kind.INVALID -> R.string.ui_proxy_invalid
        ProxyEdit.Kind.SAVED -> R.string.ui_proxy_saved
        ProxyEdit.Kind.TESTING -> R.string.ui_proxy_testing
        ProxyEdit.Kind.CONNECTED -> R.string.ui_proxy_connected
        ProxyEdit.Kind.UNREACHABLE -> R.string.ui_proxy_unreachable
        ProxyEdit.Kind.REMOVED -> R.string.ui_proxy_removed
    },
)

/** 各种语言里写法都一样，不用翻译。 */
private val ProxyType.label: String
    get() = when (this) {
        ProxyType.HTTP -> "HTTP"
        ProxyType.SOCKS5 -> "SOCKS5"
    }

@Preview(device = "id:tv_1080p")
@Composable
private fun ProxyPreview() {
    KoiTheme {
        ProxyPage(
            intro = "连接“家里的 NAS”时使用的代理。",
            state = ProxyUiState(
                saved = SavedProxy(ProxyType.SOCKS5, "192.168.1.2:1080", "koi", hasPassword = true),
                loaded = true,
                result = ProxyEdit(ProxyEdit.Kind.UNREACHABLE),
            ),
            onSave = {},
            onRemove = {},
        )
    }
}
