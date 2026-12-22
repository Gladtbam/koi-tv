package io.github.gladtbam.koi.feature.settings.licenses

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.ContentMaxWidth
import io.github.gladtbam.koi.feature.settings.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 随应用分发的开源组件列表，选一项打开 [LicenseTextScreen]。 */
@Composable
fun LicensesScreen(onOpen: (id: String) -> Unit, modifier: Modifier = Modifier) {
    // 第一次进来焦点在第一项上；从原文页返回时回到原来那一项
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, Unit)

    Surface(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .focusMemoryContainer(focusMemory)
                .focusRestorer(),
            contentPadding = PaddingValues(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical),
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
                ListItem(
                    selected = false,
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
            modifier = Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical),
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
        text = entry.source?.let { stringResource(R.string.licenses_meta_with_source, entry.license, it) } ?: entry.license,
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
    Text(text = stringResource(R.string.licenses_scroll_hint), style = MaterialTheme.typography.bodySmall, color = secondary)
}

private val PanelShape = RoundedCornerShape(12.dp)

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

/** 只看不选的面板，进来就获得焦点：上下键每次滚三分之一屏，翻页键和频道键滚一屏。 */
@Composable
internal fun ScrollingPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    // 连按时动画还没走完，下一次在上一次的目标上接着加，不从当前位置算
    var target by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { focusRequester.tryRequestFocus() }

    Box(
        modifier = modifier
            .clip(PanelShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .focusRequester(focusRequester)
            .onPreviewKeyEvent { event ->
                val viewport = scrollState.viewportSize
                val delta = when (event.key) {
                    Key.DirectionDown -> viewport / 3
                    Key.DirectionUp -> -viewport / 3
                    Key.PageDown, Key.ChannelDown -> viewport * 9 / 10
                    Key.PageUp, Key.ChannelUp -> -viewport * 9 / 10
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) {
                    val from = if (scrollState.isScrollInProgress) target else scrollState.value
                    target = (from + delta).coerceIn(0, scrollState.maxValue)
                    scope.launch { scrollState.animateScrollTo(target, tween(SCROLL_MS, easing = LinearEasing)) }
                }
                true
            }
            .focusable(),
    ) {
        Box(
            modifier = Modifier
                .verticalScroll(scrollState)
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) { content() }
        ScrollIndicator(
            state = scrollState,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .padding(vertical = 12.dp, horizontal = 6.dp)
                .width(4.dp),
        )
    }
}

private const val SCROLL_MS = 150

/** 右边的滚动位置条，只在原文超过一屏时显示。位置只在绘制时读，滚动时不重组。 */
@Composable
private fun ScrollIndicator(state: ScrollState, modifier: Modifier = Modifier) {
    if (state.maxValue <= 0 || state.maxValue == Int.MAX_VALUE) return
    val color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    Box(
        modifier = modifier.drawBehind {
            val total = (state.maxValue + state.viewportSize).toFloat()
            val thumb = (size.height * state.viewportSize / total).coerceAtLeast(size.width * 4)
            val top = (size.height - thumb) * state.value / state.maxValue
            drawRoundRect(
                color = color,
                topLeft = Offset(0f, top),
                size = Size(size.width, thumb),
                cornerRadius = CornerRadius(size.width / 2),
            )
        },
    )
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
            text = LicenseText.Loaded("MIT License\n\nCopyright (c) 2025 peerless2012\n\nPermission is hereby granted…"),
        )
    }
}
