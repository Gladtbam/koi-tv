package io.github.gladtbam.koi.feature.settings.fonts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.MissingFont
import io.github.gladtbam.koi.core.data.fonts.FallbackFontStatus
import io.github.gladtbam.koi.core.data.fonts.FallbackFonts
import io.github.gladtbam.koi.core.data.fonts.FontImportReport
import io.github.gladtbam.koi.core.data.fonts.FontPackState
import io.github.gladtbam.koi.core.data.fonts.FontRejection
import io.github.gladtbam.koi.core.data.fonts.LocalFont
import io.github.gladtbam.koi.core.data.fonts.RejectedFont
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.fonts.FontFace
import io.github.gladtbam.koi.core.fonts.FontPack
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.loadErrorMessage
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.feature.settings.ContentMaxWidth
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SectionTitle
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun FontsScreen(modifier: Modifier = Modifier, viewModel: FontsViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // 只在页面显示时接收上传
    LifecycleStartEffect(viewModel) {
        viewModel.startUpload()
        onStopOrDispose { viewModel.stopUpload() }
    }
    FontsContent(
        uiState = uiState,
        onDelete = viewModel::delete,
        onSync = viewModel::syncNow,
        actions = FontRuleActions(
            downloadPack = viewModel::downloadPack,
            cancelPack = viewModel::cancelPack,
            deletePack = viewModel::deletePack,
            chooseForStyle = viewModel::setStyleSubstitute,
            chooseForFont = viewModel::setFontSubstitute,
        ),
        modifier = modifier,
    )
}

/** 字体包和替代规则的操作。 */
internal class FontRuleActions(
    val downloadPack: (FontPack) -> Unit = {},
    val cancelPack: (FontPack) -> Unit = {},
    val deletePack: (FontPack) -> Unit = {},
    val chooseForStyle: (SubtitleFontStyle, String?) -> Unit = { _, _ -> },
    val chooseForFont: (String, String?) -> Unit = { _, _ -> },
)

@Composable
internal fun FontsContent(
    uiState: FontsUiState,
    onDelete: (fileName: String) -> Unit,
    onSync: () -> Unit,
    modifier: Modifier = Modifier,
    actions: FontRuleActions = FontRuleActions(),
) {
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, Unit)
    val chooser = remember { SubstituteChooser() }

    Surface(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .focusMemoryContainer(focusMemory)
                .focusRestorer(),
            contentPadding = PaddingValues(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(text = stringResource(R.string.fonts_title), style = MaterialTheme.typography.headlineMedium)
            }
            item { Paragraph(stringResource(R.string.fonts_intro)) }
            uploadSection(uiState.upload, uiState.lastImport, focusMemory)
            importedSection(uiState.imported, focusMemory, onDelete)
            packsSection(uiState, focusMemory, actions.downloadPack, actions.cancelPack, actions.deletePack)
            rulesSection(uiState, chooser, focusMemory, actions.chooseForStyle)
            missingSection(uiState, chooser, focusMemory, actions.chooseForFont)
            serverSection(uiState.server, focusMemory, onSync)
            item { SectionTitle(stringResource(R.string.fonts_bundled)) }
            item {
                // 能获得焦点，往下滚动时这一节也能看到
                ListItem(
                    selected = false,
                    onClick = {},
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "bundled"),
                    headlineContent = { Text(stringResource(R.string.fonts_bundled_name)) },
                    supportingContent = { Text(stringResource(R.string.fonts_bundled_detail)) },
                )
            }
        }
    }
}

/**
 * 上传地址。整块可以获得焦点，进页面时焦点在这里，页面从顶上开始显示，不会滚到下面的按钮把地址挡住。
 */
private fun LazyListScope.uploadSection(upload: UploadState, lastImport: FontImportReport?, focusMemory: FocusMemory) {
    item { SectionTitle(stringResource(R.string.fonts_upload)) }
    item {
        val urls = (upload as? UploadState.Ready)?.urls.orEmpty()
        ListItem(
            selected = false,
            onClick = {},
            modifier = Modifier
                .widthIn(max = ContentMaxWidth)
                .restorableFocus(focusMemory, key = "upload", isDefault = true),
            headlineContent = {
                Column {
                    when {
                        upload == UploadState.Starting -> Text(stringResource(R.string.fonts_upload_starting))
                        upload == UploadState.Failed -> Text(stringResource(R.string.fonts_upload_failed))
                        urls.isEmpty() -> Text(stringResource(R.string.fonts_upload_no_network))
                        else -> {
                            Text(stringResource(R.string.fonts_upload_open))
                            urls.forEach { url ->
                                Text(
                                    text = url,
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    style = MaterialTheme.typography.headlineSmall,
                                )
                            }
                        }
                    }
                }
            },
            supportingContent = if (urls.isNotEmpty()) {
                { Text(stringResource(R.string.fonts_upload_formats)) }
            } else {
                null
            },
        )
    }
    lastImport?.let { report -> item { ImportResult(report) } }
}

@Composable
private fun ImportResult(report: FontImportReport) {
    val lines = buildList {
        if (report.imported.isNotEmpty()) {
            add(stringResource(R.string.fonts_import_done, report.imported.size))
        }
        if (report.rejected.isNotEmpty()) {
            add(
                stringResource(
                    R.string.fonts_import_rejected,
                    report.rejected.size,
                    report.rejected.map { rejectedText(it) }.joinToString(stringResource(R.string.fonts_list_separator)),
                ),
            )
        }
        if (isEmpty()) add(stringResource(R.string.fonts_import_nothing))
    }
    lines.forEach { line ->
        Text(
            text = line,
            modifier = Modifier
                .widthIn(max = ContentMaxWidth)
                .padding(top = 8.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.secondary,
        )
    }
}

@Composable
private fun rejectedText(font: RejectedFont): String {
    val reason = when (font.reason) {
        FontRejection.NOT_A_FONT -> R.string.fonts_reject_not_font
        FontRejection.UNSUPPORTED_FORMAT -> R.string.fonts_reject_web_font
        FontRejection.TOO_LARGE -> R.string.fonts_reject_too_large
        FontRejection.NO_SPACE -> R.string.fonts_reject_no_space
        FontRejection.FAILED -> R.string.fonts_reject_failed
    }
    return stringResource(R.string.fonts_reject_item, font.name, stringResource(reason))
}

private fun LazyListScope.importedSection(
    imported: List<LocalFont>?,
    focusMemory: FocusMemory,
    onDelete: (String) -> Unit,
) {
    item {
        SectionTitle(
            if (imported.isNullOrEmpty()) {
                stringResource(R.string.fonts_imported)
            } else {
                stringResource(R.string.fonts_imported_count, imported.size, megabytes(imported.totalBytes()))
            },
        )
    }
    when {
        imported == null -> Unit
        imported.isEmpty() -> item { Paragraph(stringResource(R.string.fonts_imported_empty)) }
        else -> items(imported, key = { "imported/${it.fileName}" }) { font ->
            ImportedFontRow(
                font = font,
                onDelete = { onDelete(font.fileName) },
                modifier = Modifier.restorableFocus(focusMemory, key = "imported/${font.fileName}"),
            )
        }
    }
}

/** 删除要按两次：第一次只换成确认的文字，焦点离开或过几秒后恢复原样。 */
@Composable
private fun ImportedFontRow(font: LocalFont, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    var confirming by remember { mutableStateOf(false) }
    LaunchedEffect(confirming) {
        if (confirming) {
            delay(DELETE_CONFIRM_MS)
            confirming = false
        }
    }
    ListItem(
        selected = false,
        onClick = { if (confirming) onDelete() else confirming = true },
        modifier = modifier
            .widthIn(max = ContentMaxWidth)
            .onFocusChanged { if (!it.isFocused) confirming = false },
        headlineContent = { Text(text = faceName(font.faces), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                text = stringResource(R.string.fonts_file_detail, font.fileName, megabytes(font.sizeBytes)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Text(stringResource(if (confirming) R.string.fonts_delete_confirm else R.string.fonts_delete))
        },
    )
}

internal const val DELETE_CONFIRM_MS = 5_000L

private fun LazyListScope.serverSection(server: ServerFonts?, focusMemory: FocusMemory, onSync: () -> Unit) {
    item { SectionTitle(stringResource(R.string.fonts_server)) }
    if (server == null) {
        item { Paragraph(stringResource(R.string.fonts_server_no_account)) }
        return
    }
    if (server.type == ServerType.EMBY) {
        item { Paragraph(stringResource(R.string.fonts_server_emby, server.serverName)) }
        return
    }
    val status = server.status
    item {
        Column(modifier = Modifier.widthIn(max = ContentMaxWidth)) {
            Paragraph(serverSummary(server.serverName, status))
            status?.let { ServerNotes(it) }
        }
    }
    item {
        Button(
            onClick = onSync,
            enabled = status?.syncing != true,
            modifier = Modifier
                .padding(top = 8.dp)
                .restorableFocus(focusMemory, key = "sync"),
        ) {
            Text(stringResource(if (status?.syncing == true) R.string.fonts_syncing else R.string.fonts_sync))
        }
    }
    status?.fonts?.takeIf { it.isNotEmpty() }?.let { fonts ->
        items(fonts, key = { "server/${it.fileName}" }) { font ->
            ListItem(
                selected = false,
                onClick = {},
                modifier = Modifier
                    .widthIn(max = ContentMaxWidth)
                    .restorableFocus(focusMemory, key = "server/${font.fileName}"),
                headlineContent = { Text(text = faceName(font.faces), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Text(
                        text = stringResource(R.string.fonts_file_detail, font.fileName, megabytes(font.sizeBytes)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun serverSummary(serverName: String, status: FallbackFontStatus?): String = when {
    status?.lastSyncMillis == null -> stringResource(R.string.fonts_server_never, serverName)
    status.fonts.isEmpty() && status.skippedForSize.isEmpty() && status.unsupported.isEmpty() ->
        stringResource(R.string.fonts_server_none, serverName)
    else -> stringResource(
        R.string.fonts_server_count,
        serverName,
        status.fonts.size,
        megabytes(status.fonts.totalBytes()),
    )
}

@Composable
private fun ServerNotes(status: FallbackFontStatus) {
    val separator = stringResource(R.string.fonts_list_separator)
    val locale = LocalConfiguration.current.locales[0]
    val notes = buildList {
        status.lastSyncMillis?.let { add(stringResource(R.string.fonts_server_last_sync, dateTime(it, locale))) }
        if (status.lastSyncMillis != null && status.fonts.isEmpty() && status.skippedForSize.isEmpty() &&
            status.unsupported.isEmpty()
        ) {
            add(stringResource(R.string.fonts_server_how_to))
        }
        if (status.skippedForSize.isNotEmpty()) {
            add(
                stringResource(
                    R.string.fonts_server_skipped,
                    status.skippedForSize.size,
                    megabytes(FallbackFonts.CAP_BYTES),
                    status.skippedForSize.joinToString(separator),
                ),
            )
        }
        if (status.unsupported.isNotEmpty()) {
            add(stringResource(R.string.fonts_server_unsupported, status.unsupported.size, status.unsupported.joinToString(separator)))
        }
        if (status.failedDownloads > 0) add(stringResource(R.string.fonts_server_failed_downloads, status.failedDownloads))
        status.error?.takeIf { it != ServerError.NOT_SUPPORTED }?.let {
            add(stringResource(R.string.fonts_server_error, stringResource(it.loadErrorMessage())))
        }
    }
    notes.forEach { Paragraph(it) }
}

@Composable
internal fun Paragraph(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .widthIn(max = ContentMaxWidth)
            .padding(vertical = 4.dp),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 字体名和样式，比如“方正兰亭黑 Regular”；字体集写上一共几个字形。 */
@Composable
private fun faceName(faces: List<FontFace>): String {
    val first = faces.first()
    val name = listOfNotNull(first.family, first.style).joinToString(" ")
    return if (faces.size > 1) pluralStringResource(R.plurals.fonts_face_collection, faces.size, name, faces.size) else name
}

internal fun megabytes(bytes: Long): String = String.format(Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024.0)

/** 按界面语言的格式写日期时间。 */
private fun dateTime(millis: Long, locale: Locale): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(Date(millis))

@Preview(device = "id:tv_1080p")
@Composable
private fun FontsPreview() {
    KoiTheme {
        FontsContent(
            uiState = FontsUiState(
                upload = UploadState.Ready(listOf("http://192.168.1.23:8790/abcd2345/")),
                imported = listOf(
                    LocalFont("FZLTH.ttf", 12_000_000, listOf(FontFace("方正兰亭黑_GBK", "Regular"))),
                ),
                server = ServerFonts("家里的服务器", ServerType.JELLYFIN, FallbackFontStatus(lastSyncMillis = 0)),
                packs = mapOf(FontPack.SANS_BOLD to FontPackState.Downloading(6_000_000, FontPack.SANS_BOLD.sizeBytes)),
                rules = SubstituteRules(styles = mapOf(SubtitleFontStyle.ROUNDED to "方正兰亭黑_GBK")),
                missing = listOf(MissingFont("方正准圆_GBK", "葬送的芙莉莲：第 1 集", 0)),
            ),
            onDelete = {},
            onSync = {},
        )
    }
}
