package io.github.gladtbam.koi.feature.settings.account

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.atMostHalf
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.TextDialog

/** 这台电视的名字，按下后改。 */
@Composable
internal fun DeviceNameRow(modifier: Modifier = Modifier, viewModel: DeviceNameViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    val title = stringResource(R.string.settings_device_name)
    ActionListItem(
        onClick = { editing = true },
        modifier = modifier,
        headlineContent = { Text(title) },
        supportingContent = { Text(stringResource(R.string.settings_device_name_detail)) },
        trailingContent = { Text(state.name, Modifier.atMostHalf(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
    if (editing) {
        TextDialog(
            title = title,
            label = stringResource(R.string.account_names_label),
            text = state.name,
            placeholder = state.system,
            onSave = {
                viewModel.rename(it)
                editing = false
            },
            onDismiss = { editing = false },
            description = stringResource(R.string.settings_device_name_description),
        )
    }
}
