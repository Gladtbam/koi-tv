package io.github.gladtbam.koi.feature.settings.server

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.model.PhoneField
import io.github.gladtbam.koi.feature.settings.AddressResult
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SavedTextLabels
import io.github.gladtbam.koi.feature.settings.TestedAddressPage

/** “加密 DNS”：电视解析不到服务器的域名时，Koi 自己的连接用它解析。设置里和登录页都能打开。 */
@Composable
fun EncryptedDnsScreen(modifier: Modifier = Modifier, viewModel: EncryptedDnsViewModel = hiltViewModel()) {
    RefuseRemoteInput()
    TestedAddressPage(
        viewModel = viewModel,
        labels = SavedTextLabels(
            title = stringResource(R.string.settings_dns),
            intro = stringResource(R.string.dns_intro),
            label = stringResource(R.string.dns_label),
            placeholder = stringResource(R.string.dns_placeholder),
            save = stringResource(R.string.dns_save),
            remove = stringResource(R.string.dns_remove),
        ),
        textOf = ::textOf,
        phoneField = PhoneField.DNS_ADDRESS,
        modifier = modifier,
    )
}

@StringRes
private fun textOf(result: AddressResult): Int = when (result) {
    AddressResult.INVALID -> R.string.dns_invalid
    AddressResult.TESTING -> R.string.dns_testing
    AddressResult.WORKS -> R.string.dns_works
    AddressResult.UNREACHABLE -> R.string.dns_unreachable
    AddressResult.REMOVED -> R.string.dns_removed
}
