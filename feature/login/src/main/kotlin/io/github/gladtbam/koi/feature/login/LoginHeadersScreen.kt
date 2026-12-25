package io.github.gladtbam.koi.feature.login

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.ui.CustomHeadersPage

/** 添加服务器时的“自定义请求头”，从选服务器的页面打开。 */
@Composable
fun LoginHeadersScreen(modifier: Modifier = Modifier, viewModel: LoginHeadersViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    CustomHeadersPage(
        intro = stringResource(R.string.login_headers_intro),
        state = state,
        onAdd = viewModel::add,
        onRemove = viewModel::remove,
        modifier = modifier,
    )
}
