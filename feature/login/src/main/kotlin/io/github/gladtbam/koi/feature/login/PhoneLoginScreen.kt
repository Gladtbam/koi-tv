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
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.CertificateDialog
import io.github.gladtbam.koi.core.ui.LanAddress
import io.github.gladtbam.koi.core.ui.announced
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
    uiState.untrusted?.let { CertificateDialog(it, onTrust = viewModel::trustCertificate, onDismiss = viewModel::rejectCertificate) }
}

@Composable
internal fun PhoneLoginContent(page: LanPageState, uiState: PhoneLoginUiState, modifier: Modifier = Modifier) {
    val addressFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        addressFocus.tryRequestFocus()
    }
    Surface(modifier = modifier.fillMaxSize().announced(stringResource(R.string.login_phone_title))) {
        Column(
            modifier = Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = stringResource(R.string.login_phone_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                text = stringResource(R.string.login_phone_intro),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.widthIn(max = ContentMaxWidth).padding(bottom = 8.dp),
            )
            LanAddress(
                urls = page.addresses,
                failed = page == LanPageState.Failed,
                hint = stringResource(R.string.login_phone_hint),
                modifier = Modifier.focusRequester(addressFocus),
            )
            val error = uiState.error
            val status = Modifier.widthIn(max = ContentMaxWidth).padding(top = 8.dp)
            when {
                uiState.signingIn != null -> HintText(stringResource(R.string.login_phone_signing_in, uiState.signingIn), status)
                error != null -> ErrorText(error, status)
                uiState.trusted -> HintText(stringResource(R.string.login_phone_trusted), status)
            }
        }
    }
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
