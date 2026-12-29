package io.github.gladtbam.koi.feature.settings.subtitles

import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.fonts.BundledFonts
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.model.TextSubtitleColor
import io.github.gladtbam.koi.core.model.TextSubtitleEdge
import io.github.gladtbam.koi.core.model.TextSubtitleMargin
import io.github.gladtbam.koi.core.model.TextSubtitleSize
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.SidePanelWidth
import io.github.gladtbam.koi.core.ui.SwitchListItem
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.applyTextSubtitleStyle
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.rememberSubtitleTypeface
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.screenWidth
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SectionTitle

/**
 * 设置里的文字字幕样式：左边一直显示预览，右边是字号、字体、粗细、位置、描边和颜色。
 * 按下一行从右侧弹出选项，选了马上在预览里看到，按返回键收起。
 */
@Composable
fun TextSubtitleStyleScreen(modifier: Modifier = Modifier, viewModel: TextSubtitleStyleViewModel = hiltViewModel()) {
    val style by viewModel.style.collectAsStateWithLifecycle()
    val fonts by viewModel.fonts.collectAsStateWithLifecycle()
    TextSubtitleStyleContent(
        style,
        fonts,
        onChange = viewModel::update,
        onReset = viewModel::reset,
        modifier = modifier,
    )
}

@Composable
internal fun TextSubtitleStyleContent(
    style: TextSubtitleStyle,
    /** 可以选的字体名；还没读出来时为 null。 */
    fonts: List<String>?,
    onChange: ((TextSubtitleStyle) -> TextSubtitleStyle) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 进页面时焦点在当前字号上
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, Unit)

    Surface(modifier = modifier.fillMaxSize().announced(stringResource(R.string.text_subtitle_style_title))) {
        // 标题和说明不跟着列表滚动，进页面时焦点落在选项上也看得到
        Column(
            modifier = Modifier.padding(
                start = KoiDimens.SafeAreaHorizontal,
                end = KoiDimens.SafeAreaHorizontal,
                top = KoiDimens.SafeAreaVertical,
            ),
        ) {
            Text(
                text = stringResource(R.string.text_subtitle_style_title),
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = stringResource(R.string.text_subtitle_style_intro),
                modifier = Modifier.padding(vertical = 4.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                // 预览放左边：选项面板从右边弹出，选的时候预览不被挡住
                Column(modifier = Modifier.width(previewWidth()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.text_subtitle_style_preview))
                    SubtitlePreview(style, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                    Text(
                        text = stringResource(R.string.text_subtitle_style_preview_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .focusMemoryContainer(focusMemory)
                        .focusRestorer(),
                    contentPadding = PaddingValues(bottom = KoiDimens.SafeAreaVertical),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    choiceRow(
                        title = R.string.text_subtitle_style_size,
                        entries = TextSubtitleSize.entries,
                        selected = style.size,
                        label = ::sizeLabel,
                        focusMemory = focusMemory,
                        isDefaultFocus = true,
                        onSelect = { size -> onChange { it.copy(size = size) } },
                    )
                    item(key = "font") {
                        FontRow(
                            selected = style.font ?: SubstituteRules.NOTO_SANS_CJK,
                            fonts = fonts,
                            onSelect = { font ->
                                onChange { it.copy(font = font.takeIf { it != SubstituteRules.NOTO_SANS_CJK }) }
                            },
                            modifier = Modifier.restorableFocus(focusMemory, key = "font"),
                        )
                    }
                    item(key = "bold") {
                        SwitchListItem(
                            checked = style.bold,
                            onClick = { onChange { it.copy(bold = !it.bold) } },
                            modifier = Modifier.restorableFocus(focusMemory, key = "bold"),
                            headlineContent = { Text(stringResource(R.string.text_subtitle_style_bold)) },
                        )
                    }
                    choiceRow(
                        title = R.string.text_subtitle_style_margin,
                        entries = TextSubtitleMargin.entries,
                        selected = style.margin,
                        label = ::marginLabel,
                        focusMemory = focusMemory,
                        onSelect = { margin -> onChange { it.copy(margin = margin) } },
                    )
                    choiceRow(
                        title = R.string.text_subtitle_style_edge,
                        entries = TextSubtitleEdge.entries,
                        selected = style.edge,
                        label = ::edgeLabel,
                        focusMemory = focusMemory,
                        onSelect = { edge -> onChange { it.copy(edge = edge) } },
                    )
                    choiceRow(
                        title = R.string.text_subtitle_style_color,
                        entries = TextSubtitleColor.entries,
                        selected = style.color,
                        label = ::colorLabel,
                        focusMemory = focusMemory,
                        onSelect = { color -> onChange { it.copy(color = color) } },
                    )
                    item {
                        ActionListItem(
                            // 一直可以按：按下后变成不可用的话，焦点会跳走
                            onClick = onReset,
                            modifier = Modifier
                                .padding(top = 16.dp)
                                .restorableFocus(focusMemory, key = "reset"),
                            headlineContent = { Text(stringResource(R.string.text_subtitle_style_reset)) },
                            supportingContent = { Text(textSubtitleStyleSummary(TextSubtitleStyle())) },
                        )
                    }
                }
            }
        }
    }
}

/** 选字体。只有内置的可选时说明到哪里导入；选过的字体后来删了，说明现在用的是内置的。 */
@Composable
private fun FontRow(selected: String, fonts: List<String>?, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val missing = fonts != null && fonts.none { it.equals(selected, ignoreCase = true) }
    ChoiceSettingRow(
        title = stringResource(R.string.text_subtitle_style_font),
        value = selected,
        options = fonts ?: listOf(selected),
        isSelected = { it.equals(selected, ignoreCase = true) },
        label = { it },
        onSelect = onSelect,
        closeOnSelect = false,
        dimBehind = false,
        detail = when {
            missing -> stringResource(R.string.text_subtitle_style_font_missing)
            fonts?.size == 1 -> stringResource(R.string.text_subtitle_style_font_import)
            else -> null
        },
        optionDetail = {
            if (it == SubstituteRules.NOTO_SANS_CJK) stringResource(R.string.fonts_source_bundled) else null
        },
        modifier = modifier,
    )
}

/** 一行：名字和当前值，按下从右侧弹出这一组选项。选了面板不收起、后面不变暗，左边的预览马上变。 */
private fun <T : Enum<T>> LazyListScope.choiceRow(
    @StringRes title: Int,
    entries: List<T>,
    selected: T,
    label: (T) -> Int,
    focusMemory: FocusMemory,
    onSelect: (T) -> Unit,
    isDefaultFocus: Boolean = false,
) {
    val key = entries.first().javaClass.simpleName
    item(key = key) {
        ChoiceSettingRow(
            title = stringResource(title),
            value = stringResource(label(selected)),
            options = entries,
            isSelected = { it == selected },
            label = { stringResource(label(it)) },
            onSelect = onSelect,
            closeOnSelect = false,
            dimBehind = false,
            modifier = Modifier.restorableFocus(focusMemory, key = key, isDefault = isDefaultFocus),
        )
    }
}

/**
 * 用播放器的 [SubtitleView] 画一行示例字幕，样式和播放时一样。底下从亮到暗的渐变，看得出浅色和深色画面上各是什么样子。
 * 字号和底边距都按预览框的高度缩放，比例和电视上看到的一致。
 */
@OptIn(UnstableApi::class)
@Composable
private fun SubtitlePreview(style: TextSubtitleStyle, modifier: Modifier = Modifier) {
    val colors = KoiTheme.colors
    val typeface = rememberSubtitleTypeface(style, BundledFonts.defaultVariant())
    val sample = stringResource(R.string.text_subtitle_style_preview_sample)
    val cues = remember(sample) { listOf(Cue.Builder().setText(sample).build()) }
    val scheme = MaterialTheme.colorScheme
    val bright = if (KoiTheme.style.isLight) scheme.surface else scheme.inverseSurface
    val backdrop = Brush.horizontalGradient(listOf(bright, colors.videoBackground))
    Box(modifier = modifier.clip(RoundedCornerShape(8.dp)).background(backdrop)) {
        AndroidView(
            factory = { SubtitleView(it) },
            update = { view ->
                view.applyTextSubtitleStyle(style, colors, typeface)
                view.setCues(cues)
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** 设置页里那一行的说明：当前的字号、位置、描边和颜色，换过的字体和加粗也写上。 */
@Composable
fun textSubtitleStyleSummary(style: TextSubtitleStyle): String = joinWithDot(
    listOfNotNull(
        stringResource(sizeLabel(style.size)),
        stringResource(marginLabel(style.margin)),
        stringResource(edgeLabel(style.edge)),
        stringResource(colorLabel(style.color)),
        if (style.bold) stringResource(R.string.text_subtitle_style_bold) else null,
        style.font,
    ),
)

private fun sizeLabel(size: TextSubtitleSize): Int = when (size) {
    TextSubtitleSize.SMALL -> R.string.text_subtitle_size_small
    TextSubtitleSize.STANDARD -> R.string.text_subtitle_size_standard
    TextSubtitleSize.LARGE -> R.string.text_subtitle_size_large
    TextSubtitleSize.EXTRA_LARGE -> R.string.text_subtitle_size_extra_large
}

private fun marginLabel(margin: TextSubtitleMargin): Int = when (margin) {
    TextSubtitleMargin.LOW -> R.string.text_subtitle_margin_low
    TextSubtitleMargin.STANDARD -> R.string.text_subtitle_margin_standard
    TextSubtitleMargin.HIGH -> R.string.text_subtitle_margin_high
}

private fun edgeLabel(edge: TextSubtitleEdge): Int = when (edge) {
    TextSubtitleEdge.OUTLINE -> R.string.text_subtitle_edge_outline
    TextSubtitleEdge.SHADOW -> R.string.text_subtitle_edge_shadow
    TextSubtitleEdge.BACKGROUND -> R.string.text_subtitle_edge_background
    TextSubtitleEdge.NONE -> R.string.text_subtitle_edge_none
}

private fun colorLabel(color: TextSubtitleColor): Int = when (color) {
    TextSubtitleColor.WHITE -> R.string.text_subtitle_color_white
    TextSubtitleColor.YELLOW -> R.string.text_subtitle_color_yellow
}

/** 预览的宽度。界面调大时缩小一些，右边的选项面板弹出来也挡不住它。 */
@Composable
private fun previewWidth(): Dp = minOf(480.dp, screenWidth() - KoiDimens.SafeAreaHorizontal - SidePanelWidth - 12.dp)
