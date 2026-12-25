package io.github.gladtbam.koi.feature.settings.server

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.ui.CustomHeadersPage
import io.github.gladtbam.koi.feature.settings.R

/** 设置里的“自定义请求头”：发给当前账号所在服务器的每个请求都带上。 */
@Composable
fun CustomHeadersScreen(modifier: Modifier = Modifier, viewModel: CustomHeadersViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val serverName by viewModel.serverName.collectAsStateWithLifecycle()
    CustomHeadersPage(
        intro = stringResource(R.string.settings_headers_intro, serverName),
        state = state,
        onAdd = viewModel::add,
        onRemove = viewModel::remove,
        modifier = modifier,
    )
}
