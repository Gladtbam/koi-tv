package io.github.gladtbam.koi.feature.login

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.ui.ProxyPage

/** 添加服务器时的“代理”，从选服务器的页面打开。 */
@Composable
fun LoginProxyScreen(modifier: Modifier = Modifier, viewModel: LoginProxyViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ProxyPage(
        intro = stringResource(R.string.login_proxy_intro),
        state = state,
        onSave = viewModel::save,
        onRemove = viewModel::remove,
        modifier = modifier,
    )
}
