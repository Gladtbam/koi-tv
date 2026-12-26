package io.github.gladtbam.koi.feature.settings.transfer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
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
import io.github.gladtbam.koi.core.data.transfer.SettingsImport
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeStyle
import io.github.gladtbam.koi.core.designsystem.theme.savedKoiThemeStyle
import io.github.gladtbam.koi.core.ui.LanAddress
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.feature.settings.ContentMaxWidth
import io.github.gladtbam.koi.feature.settings.Paragraph
import io.github.gladtbam.koi.feature.settings.R

@Composable
fun SettingsTransferScreen(modifier: Modifier = Modifier, viewModel: SettingsTransferViewModel = hiltViewModel()) {
    val page by viewModel.page.collectAsStateWithLifecycle()
    val lastImport by viewModel.lastImport.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.start()
        onStopOrDispose { viewModel.stop() }
    }
    SettingsTransferContent(page, lastImport, savedKoiThemeStyle(), modifier)
}

@Composable
internal fun SettingsTransferContent(
    page: LanPageState,
    lastImport: SettingsImport?,
    themeStyle: KoiThemeStyle,
    modifier: Modifier = Modifier,
) {
    val focusMemory = rememberFocusMemory()
    // 导入的设置换了主题时页面会重建，焦点要再放回来
    RestoreFocusEffect(focusMemory, themeStyle)

    Surface(modifier = modifier.fillMaxSize().announced(stringResource(R.string.transfer_title))) {
        Column(
            modifier = Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = stringResource(R.string.transfer_title), style = MaterialTheme.typography.headlineMedium)
            // 导入的结果换掉说明，不写在地址下面：界面放到最大、有几个地址时下面放不下
            if (lastImport == null) Paragraph(stringResource(R.string.transfer_intro)) else ImportResult(lastImport)
            LanAddress(
                urls = page.addresses,
                failed = page == LanPageState.Failed,
                notAllowed = page == LanPageState.NotAllowed,
                hint = stringResource(R.string.transfer_hint),
                modifier = Modifier.restorableFocus(focusMemory, key = "address", isDefault = true),
            )
        }
    }
}

@Composable
private fun ImportResult(result: SettingsImport) {
    val text = importText(result)
    Text(
        text = text,
        modifier = Modifier.widthIn(max = ContentMaxWidth).spokenNow(text),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.secondary,
    )
}

@Composable
private fun importText(result: SettingsImport): String = when (result) {
    is SettingsImport.Done -> {
        val skipped = result.skippedHomeLayouts
        if (skipped == 0) {
            stringResource(R.string.transfer_done)
        } else {
            pluralStringResource(R.plurals.transfer_done_skipped, skipped, skipped)
        }
    }
    SettingsImport.NotSettings -> stringResource(R.string.transfer_not_settings)
    SettingsImport.TooNew -> stringResource(R.string.transfer_too_new)
    SettingsImport.Failed -> stringResource(R.string.transfer_failed)
}

@Preview(device = "id:tv_1080p")
@Composable
private fun SettingsTransferContentPreview() {
    KoiTheme {
        SettingsTransferContent(
            page = LanPageState.Ready(listOf("http://192.168.1.23:8790")),
            lastImport = SettingsImport.Done(skippedHomeLayouts = 1),
            themeStyle = KoiThemeStyle.BLUE,
        )
    }
}
