package io.github.gladtbam.koi.feature.settings.licenses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.ScrollingPanel
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.feature.settings.ContentMaxWidth
import io.github.gladtbam.koi.feature.settings.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 随应用分发的开源组件列表，选一项打开 [LicenseTextScreen]。 */
@Composable
fun LicensesScreen(onOpen: (id: String) -> Unit, modifier: Modifier = Modifier) {
    // 第一次进来焦点在第一项上；从原文页返回时回到原来那一项
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, Unit)

    Surface(modifier = modifier.fillMaxSize().announced(stringResource(R.string.licenses_title))) {
        LazyColumn(
            modifier = Modifier
                .focusMemoryContainer(focusMemory)
                .focusRestorer(),
            contentPadding = PaddingValues(
                horizontal = KoiDimens.SafeAreaHorizontal,
                vertical = KoiDimens.SafeAreaVertical,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(text = stringResource(R.string.licenses_title), style = MaterialTheme.typography.headlineMedium)
            }
            item {
                Text(
                    text = stringResource(R.string.licenses_intro),
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .padding(bottom = 16.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(LicenseEntries, key = { it.id }) { entry ->
                ActionListItem(
                    onClick = { onOpen(entry.id) },
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = entry.id, isDefault = entry === LicenseEntries.first()),
                    headlineContent = { Text(text = entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(text = entry.license, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}

/** 许可证原文页：上面是组件的名称、许可证和源代码地址，下面是可以用上下键滚动的原文。 */
@Composable
fun LicenseTextScreen(id: String, modifier: Modifier = Modifier) {
    val entry = remember(id) { licenseEntry(id) }
    val context = LocalContext.current
    val text by produceState<LicenseText>(LicenseText.Loading, entry) {
        val asset = entry?.asset
        value = if (asset == null) {
            LicenseText.Failed
        } else {
            withContext(Dispatchers.IO) {
                runCatching { context.assets.open(asset).bufferedReader().use { it.readText() } }
            }.fold(onSuccess = { LicenseText.Loaded(expandTabs(it)) }, onFailure = { LicenseText.Failed })
        }
    }
    LicenseTextContent(entry = entry, text = text, modifier = modifier)
}

internal sealed interface LicenseText {
    data object Loading : LicenseText
    data object Failed : LicenseText
    data class Loaded(val text: String) : LicenseText
}

@Composable
internal fun LicenseTextContent(entry: LicenseEntry?, text: LicenseText, modifier: Modifier = Modifier) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(
                horizontal = KoiDimens.SafeAreaHorizontal,
                vertical = KoiDimens.SafeAreaVertical,
            ),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (entry == null) {
                Text(text = stringResource(R.string.licenses_not_found), style = MaterialTheme.typography.bodyLarge)
                return@Column
            }
            LicenseHeader(entry)
            Spacer(Modifier.height(12.dp))
            val body = when (text) {
                LicenseText.Loading -> ""
                LicenseText.Failed -> stringResource(R.string.licenses_load_error)
                is LicenseText.Loaded -> text.text
            }
            ScrollingTextPanel(
                text = AnnotatedString(body),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun LicenseHeader(entry: LicenseEntry) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Text(text = entry.name, style = MaterialTheme.typography.headlineSmall)
    Text(
        text = entry.source?.let { stringResource(R.string.licenses_meta_with_source, entry.license, it) }
            ?: entry.license,
        style = MaterialTheme.typography.bodyMedium,
        color = secondary,
    )
    if (entry.includes.isNotEmpty()) {
        val separator = stringResource(R.string.licenses_list_separator)
        Text(
            text = stringResource(R.string.licenses_includes, entry.includes.joinToString(separator)),
            style = MaterialTheme.typography.bodyMedium,
            color = secondary,
        )
    }
    entry.note?.let { note ->
        Text(text = stringResource(note), style = MaterialTheme.typography.bodyMedium)
    }
    Text(
        text = stringResource(R.string.licenses_scroll_hint),
        style = MaterialTheme.typography.bodySmall,
        color = secondary,
    )
}

/**
 * 长文面板，用 [ScrollingPanel] 滚动。
 * 许可证原文大多按 80 列手动换行，用等宽字体照原样排，不重新折行；隐私政策这类按段落排。
 */
@Composable
internal fun ScrollingTextPanel(text: AnnotatedString, textStyle: TextStyle, modifier: Modifier = Modifier) {
    ScrollingPanel(modifier) {
        Text(
            text = text,
            modifier = Modifier.fillMaxWidth(),
            style = textStyle,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** 把制表符展开成空格，按 8 列一格对齐。等宽排版下制表符的宽度不可靠。 */
internal fun expandTabs(text: String, tabSize: Int = 8): String {
    if ('\t' !in text) return text
    val out = StringBuilder(text.length + 64)
    var column = 0
    for (c in text) {
        when (c) {
            '\t' -> {
                val spaces = tabSize - column % tabSize
                repeat(spaces) { out.append(' ') }
                column += spaces
            }
            '\n' -> {
                out.append(c)
                column = 0
            }
            else -> {
                out.append(c)
                column++
            }
        }
    }
    return out.toString()
}

@Preview(device = "id:tv_1080p")
@Composable
private fun LicensesPreview() {
    KoiTheme { LicensesScreen(onOpen = {}) }
}

@Preview(device = "id:tv_1080p")
@Composable
private fun LicenseTextPreview() {
    KoiTheme {
        LicenseTextContent(
            entry = licenseEntry("libass-android"),
            text = LicenseText
                .Loaded("MIT License\n\nCopyright (c) 2025 peerless2012\n\nPermission is hereby granted…"),
        )
    }
}
