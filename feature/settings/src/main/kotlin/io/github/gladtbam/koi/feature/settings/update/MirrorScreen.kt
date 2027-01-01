package io.github.gladtbam.koi.feature.settings.update

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import io.github.gladtbam.koi.core.model.PhoneField
import io.github.gladtbam.koi.feature.settings.AddressResult
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SavedTextLabels
import io.github.gladtbam.koi.feature.settings.TestedAddressPage

/** 设置里的“下载镜像”：GitHub 很慢或连不上时，更新和字体包经过它下载。 */
@Composable
fun MirrorScreen(modifier: Modifier = Modifier, viewModel: MirrorViewModel = hiltViewModel()) {
    TestedAddressPage(
        viewModel = viewModel,
        labels = SavedTextLabels(
            title = stringResource(R.string.settings_mirror),
            intro = stringResource(R.string.mirror_intro),
            label = stringResource(R.string.mirror_label),
            placeholder = stringResource(R.string.mirror_placeholder),
            save = stringResource(R.string.mirror_save),
            remove = stringResource(R.string.mirror_remove),
        ),
        textOf = ::textOf,
        phoneField = PhoneField.MIRROR_ADDRESS,
        modifier = modifier,
    )
}

@StringRes
private fun textOf(result: AddressResult): Int = when (result) {
    AddressResult.INVALID -> R.string.mirror_invalid
    AddressResult.TESTING -> R.string.mirror_testing
    AddressResult.WORKS -> R.string.mirror_works
    AddressResult.UNREACHABLE -> R.string.mirror_unreachable
    AddressResult.REMOVED -> R.string.mirror_removed
}
