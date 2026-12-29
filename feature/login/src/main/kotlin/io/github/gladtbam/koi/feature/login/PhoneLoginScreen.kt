package io.github.gladtbam.koi.feature.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.CertificateDialog
import io.github.gladtbam.koi.core.ui.LanAddress
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.tryRequestFocus

/**
 * 用手机登录：显示局域网地址和二维码，在手机上输入服务器地址、用户名和密码，电视直接登录。
 * [address] 是手机表单里先填好的服务器地址。登录成功后调用 [onSignedIn]，见 [LoginScreen]。
 */
@Composable
fun PhoneLoginScreen(
    address: String,
    modifier: Modifier = Modifier,
    onSignedIn: (account: String) -> Unit = {},
    viewModel: PhoneLoginViewModel = hiltViewModel<PhoneLoginViewModel, PhoneLoginViewModel.Factory>(
        creationCallback = { factory -> factory.create(address) },
    ),
) {
    val page by viewModel.page.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.start()
        onStopOrDispose { viewModel.stop() }
    }
    LaunchedEffect(uiState.savedAccount) {
        uiState.savedAccount?.let(onSignedIn)
    }
    PhoneLoginContent(page = page, uiState = uiState, modifier = modifier)
    uiState.untrusted?.let {
        CertificateDialog(it, onTrust = viewModel::trustCertificate, onDismiss = viewModel::rejectCertificate)
    }
    uiState.newAddress?.let {
        NewAddressDialog(it, onAdd = viewModel::addAddress, onDismiss = viewModel::rejectAddress)
    }
}

@Composable
internal fun PhoneLoginContent(page: LanPageState, uiState: PhoneLoginUiState, modifier: Modifier = Modifier) {
    RefuseRemoteInput()
    val addressFocus = remember { FocusRequester() }
    // 到点切换主题时页面重新挂上去，焦点会丢
    LaunchedEffect(KoiTheme.style) {
        withFrameNanos { }
        addressFocus.tryRequestFocus()
    }
    Surface(modifier = modifier.fillMaxSize().announced(stringResource(R.string.login_phone_title))) {
        Column(
            modifier = Modifier.padding(
                horizontal = KoiDimens.SafeAreaHorizontal,
                vertical = KoiDimens.SafeAreaVertical,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = stringResource(R.string.login_phone_title), style = MaterialTheme.typography.headlineMedium)
            LoginStatus(uiState, Modifier.widthIn(max = ContentMaxWidth).padding(bottom = 8.dp))
            LanAddress(
                urls = page.addresses,
                failed = page == LanPageState.Failed,
                notAllowed = page == LanPageState.NotAllowed,
                hint = stringResource(R.string.login_phone_hint),
                modifier = Modifier.focusRequester(addressFocus),
            )
        }
    }
}

/** 手机提交以前是说明，之后换成登录的进展。写在地址上面：界面放到最大、有几个地址时，地址下面放不下。 */
@Composable
private fun LoginStatus(uiState: PhoneLoginUiState, modifier: Modifier = Modifier) {
    val error = uiState.error
    val status = when {
        uiState.signingIn != null -> stringResource(R.string.login_phone_signing_in, uiState.signingIn)
        error != null -> return ErrorText(error, modifier)
        uiState.trusted -> stringResource(R.string.login_phone_trusted)
        else -> null
    }
    HintText(status ?: stringResource(R.string.login_phone_intro), modifier.spokenNow(status))
}

private val ContentMaxWidth = 720.dp

@Preview(device = "id:tv_1080p")
@Composable
private fun PhoneLoginPreview() {
    KoiTheme {
        PhoneLoginContent(
            page = LanPageState.Ready(listOf("http://192.168.1.23:8790")),
            uiState = PhoneLoginUiState(signingIn = "小明"),
        )
    }
}
