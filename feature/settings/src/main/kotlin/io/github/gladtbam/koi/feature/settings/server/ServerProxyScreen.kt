package io.github.gladtbam.koi.feature.settings.server

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.ui.ProxyPage
import io.github.gladtbam.koi.feature.settings.R

/** 设置里的“代理”：连接当前账号所在的服务器时用。 */
@Composable
fun ServerProxyScreen(modifier: Modifier = Modifier, viewModel: ServerProxyViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val serverName by viewModel.serverName.collectAsStateWithLifecycle()
    ProxyPage(
        intro = stringResource(R.string.settings_proxy_intro, serverName),
        state = state,
        onSave = viewModel::save,
        onRemove = viewModel::remove,
        modifier = modifier,
    )
}
