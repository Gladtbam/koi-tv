package io.github.gladtbam.koi.feature.login

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.designsystem.component.KoiTextField
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.focusLine
import io.github.gladtbam.koi.core.ui.tryRequestFocus

/**
 * 登录：左边用户名和密码，右边快速连接代码。
 *
 * 登录成功后会话保存好时调用 [onSignedIn]，参数是会话的 key。换了账号时应用自己会切到新账号的首页；
 * 登录的就是当前账号时页面不会变，要靠这个回调退出登录流程。
 */
@Composable
fun LoginScreen(
    server: ServerInfo,
    onPhoneLogin: () -> Unit,
    modifier: Modifier = Modifier,
    onSignedIn: (account: String) -> Unit = {},
    viewModel: LoginViewModel = hiltViewModel<LoginViewModel, LoginViewModel.Factory>(
        creationCallback = { factory -> factory.create(server) },
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(uiState.savedAccount) {
        uiState.savedAccount?.let(onSignedIn)
    }
    LoginContent(
        server = server,
        uiState = uiState,
        onSignIn = viewModel::signIn,
        onRetryQuickConnect = viewModel::startQuickConnect,
        onPhoneLogin = onPhoneLogin,
        modifier = modifier,
    )
}

@Composable
internal fun LoginContent(
    server: ServerInfo,
    uiState: LoginUiState,
    onSignIn: (username: String, password: String) -> Unit,
    onRetryQuickConnect: () -> Unit,
    onPhoneLogin: () -> Unit,
    modifier: Modifier = Modifier,
    username: TextFieldState = rememberTextFieldState(),
    password: TextFieldState = rememberTextFieldState(),
) {
    RefuseRemoteInput()
    val usernameFocus = remember { FocusRequester() }
    val signInFocus = remember { FocusRequester() }
    val submit: () -> Unit = {
        if (username.text.isBlank()) {
            usernameFocus.tryRequestFocus()
        } else {
            onSignIn(username.text.toString(), password.text.toString())
        }
    }

    // 到点切换主题时页面重新挂上去，焦点会丢
    LaunchedEffect(KoiTheme.style) {
        withFrameNanos { }
        usernameFocus.tryRequestFocus()
    }

    Surface(modifier = modifier.fillMaxSize().announced(stringResource(R.string.login_title, server.name))) {
        Column(
            modifier = Modifier.padding(
                horizontal = KoiDimens.SafeAreaHorizontal,
                vertical = KoiDimens.SafeAreaVertical,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.login_title, server.name),
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = stringResource(
                    R.string.login_server_summary,
                    server.baseUrl,
                    server.type.productName,
                    server.version,
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(KoiDimens.ColumnGap),
            ) {
                Column(
                    // 界面调大后这一栏比屏幕高
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.login_password_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    KoiTextField(
                        state = username,
                        label = stringResource(R.string.login_username_label),
                        modifier = Modifier.focusRequester(usernameFocus),
                    )
                    KoiTextField(
                        state = password,
                        label = stringResource(R.string.login_password_label),
                        secure = true,
                        imeAction = ImeAction.Done,
                        onImeAction = submit,
                    )
                    Row(
                        // 从密码框按下键先到“登录”，不会落到更宽的“用手机登录”上
                        modifier = Modifier.focusLine().focusRestorer(signInFocus).focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Button(onClick = submit, modifier = Modifier.focusRequester(signInFocus)) {
                            Text(
                                text = stringResource(
                                    if (uiState.signingIn) R.string.login_signing_in else R.string.login_sign_in,
                                ),
                            )
                        }
                        PhoneLoginButton(onClick = onPhoneLogin)
                    }
                    uiState.error?.let { error ->
                        val shown = remember { BringIntoViewRequester() }
                        LaunchedEffect(error) { shown.bringIntoView() }
                        ErrorText(error, modifier = Modifier.bringIntoViewRequester(shown))
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.login_quick_connect_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    QuickConnectPanel(
                        state = uiState.quickConnect,
                        // 重试后这个按钮会消失，右边一栏再没有能获得焦点的控件：先把焦点交给“登录”
                        onRetry = {
                            signInFocus.tryRequestFocus()
                            onRetryQuickConnect()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickConnectPanel(state: QuickConnectUi, onRetry: () -> Unit) {
    when (state) {
        QuickConnectUi.Loading -> HintText(stringResource(R.string.login_quick_connect_loading))
        QuickConnectUi.Unavailable -> HintText(stringResource(R.string.login_quick_connect_unavailable))
        is QuickConnectUi.Code -> {
            HintText(stringResource(R.string.login_quick_connect_hint))
            Text(
                text = state.code,
                style = MaterialTheme.typography.headlineLarge.copy(letterSpacing = 0.3.em),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        is QuickConnectUi.Failed -> {
            ErrorText(state.error)
            Button(onClick = onRetry) {
                Text(text = stringResource(R.string.login_quick_connect_retry))
            }
        }
    }
}

@Preview(device = "id:tv_1080p")
@Composable
private fun LoginPreview() {
    KoiTheme {
        LoginContent(
            server = ServerInfo(
                id = "1",
                name = "家里的 NAS",
                version = "12.0.0",
                type = ServerType.JELLYFIN,
                baseUrl = "http://192.168.1.10:8096",
            ),
            uiState = LoginUiState(
                quickConnect = QuickConnectUi.Code("482913"),
                error = ServerError.INVALID_CREDENTIALS,
            ),
            onSignIn = { _, _ -> },
            onRetryQuickConnect = {},
            onPhoneLogin = {},
        )
    }
}
