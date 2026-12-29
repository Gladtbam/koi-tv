package io.github.gladtbam.koi.feature.settings.storage

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.category.InfoItem
import io.github.gladtbam.koi.feature.settings.category.SettingsPage
import io.github.gladtbam.koi.feature.settings.category.settingRow
import io.github.gladtbam.koi.feature.settings.category.spokenInfo

/** 设置里的“存储占用”：图片缓存、字体、字幕和截图各占多少空间，按两次确认键清除一类。 */
@Composable
fun StorageScreen(modifier: Modifier = Modifier, viewModel: StorageViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    StorageContent(uiState, viewModel::clear, modifier)
}

@Composable
private fun StorageContent(uiState: StorageUiState, onClear: (StorageKind) -> Unit, modifier: Modifier = Modifier) {
    val focusMemory = rememberFocusMemory()
    val usage = uiState.usage
    val totals = listOf(
        stringResource(R.string.storage_total) to sizeText(usage?.totalBytes),
        stringResource(R.string.storage_other) to sizeText(usage?.otherBytes),
        stringResource(R.string.storage_free) to sizeText(usage?.freeBytes),
    )
    SettingsPage(
        title = stringResource(R.string.settings_storage),
        focusMemory = focusMemory,
        modifier = modifier,
        info = spokenInfo(*totals.toTypedArray()),
        infoPending = usage == null,
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                totals.forEach { (label, value) -> InfoItem(label, value) }
            }
        }
        items(StorageKind.entries, key = { it }) { kind ->
            StorageRow(
                kind = kind,
                bytes = usage?.clearable?.get(kind),
                clearing = uiState.clearing == kind,
                onClear = { onClear(kind) },
                modifier = Modifier.settingRow(focusMemory, kind.name, isDefault = kind == StorageKind.entries.first()),
            )
        }
    }
}

/** 按一次先问，再按一次才清除；移开焦点就取消。空的按了没有反应。 */
@Composable
private fun StorageRow(
    kind: StorageKind,
    bytes: Long?,
    clearing: Boolean,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirming by remember { mutableStateOf(false) }
    // 在这一行上清除过：清除完念出还剩多少
    var cleared by remember { mutableStateOf(false) }
    val (title, detail) = kindText(kind)
    val prompt = when {
        clearing -> stringResource(R.string.storage_clearing)
        confirming -> stringResource(R.string.storage_confirm)
        else -> null
    }
    val size = sizeText(bytes)
    ActionListItem(
        onClick = {
            if (confirming) {
                cleared = true
                onClear()
            }
            confirming = !confirming && !clearing && bytes != null && bytes > 0
        },
        modifier = modifier
            .onFocusChanged {
                if (!it.hasFocus) {
                    confirming = false
                    cleared = false
                }
            }
            .spokenNow(prompt ?: size.takeIf { cleared }),
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(prompt ?: stringResource(detail)) },
        trailingContent = { Text(size, style = MaterialTheme.typography.titleMedium) },
    )
}

private fun kindText(kind: StorageKind): Pair<Int, Int> = when (kind) {
    StorageKind.IMAGES -> R.string.storage_images to R.string.storage_images_detail
    StorageKind.IMPORTED_FONTS -> R.string.storage_imported_fonts to R.string.storage_imported_fonts_detail
    StorageKind.FONT_PACKS -> R.string.fonts_packs to R.string.storage_font_packs_detail
    StorageKind.SERVER_FONTS -> R.string.fonts_server to R.string.storage_server_fonts_detail
    StorageKind.SUBTITLES -> R.string.storage_subtitles to R.string.storage_subtitles_detail
    StorageKind.SCREENSHOTS -> R.string.storage_screenshots to R.string.storage_screenshots_detail
}

/** 还没算出来时是“…”。 */
@Composable
private fun sizeText(bytes: Long?): String =
    bytes?.let { Formatter.formatShortFileSize(LocalContext.current, it) } ?: "…"

@Preview(device = "id:tv_1080p")
@Composable
private fun StoragePreview() {
    val clearable = StorageKind.entries.associateWith { 20_000_000L * it.ordinal }
    KoiTheme {
        StorageContent(
            StorageUiState(StorageUsage(totalBytes = 230_000_000, freeBytes = 3_200_000_000, clearable)),
            onClear = {},
        )
    }
}
