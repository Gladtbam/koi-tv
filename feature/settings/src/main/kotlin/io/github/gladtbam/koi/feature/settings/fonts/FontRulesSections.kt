package io.github.gladtbam.koi.feature.settings.fonts

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.MissingFont
import io.github.gladtbam.koi.core.data.fonts.FontPackError
import io.github.gladtbam.koi.core.data.fonts.FontPackState
import io.github.gladtbam.koi.core.data.fonts.FontPacks
import io.github.gladtbam.koi.core.fonts.FontPack
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.TrackListItem
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.feature.settings.ContentMaxWidth
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SectionTitle
import kotlinx.coroutines.delay

/** 展开了哪一行的选项，选完后焦点回到哪一行。 */
internal class SubstituteChooser {
    var expanded by mutableStateOf<String?>(null)
    var refocus by mutableStateOf<String?>(null)

    fun toggle(key: String) {
        expanded = if (expanded == key) null else key
    }

    fun chosen(key: String) {
        expanded = null
        refocus = key
    }
}

internal fun LazyListScope.packsSection(
    state: FontsUiState,
    focusMemory: FocusMemory,
    onDownload: (FontPack) -> Unit,
    onCancel: (FontPack) -> Unit,
    onDelete: (FontPack) -> Unit,
) {
    item { SectionTitle(stringResource(R.string.fonts_packs)) }
    item { Paragraph(stringResource(R.string.fonts_packs_intro)) }
    items(FontPack.entries, key = { "pack/${it.name}" }) { pack ->
        PackRow(
            pack = pack,
            state = state.packs[pack] ?: FontPackState.Missing,
            inSystem = pack == FontPack.SERIF && state.systemHasSerif,
            onDownload = { onDownload(pack) },
            onCancel = { onCancel(pack) },
            onDelete = { onDelete(pack) },
            modifier = Modifier.restorableFocus(focusMemory, key = "pack/${pack.name}"),
        )
    }
}

/** 下载、取消、删除都在这一行上按确认键；删除和导入的字体一样要按两次。 */
@Composable
private fun PackRow(
    pack: FontPack,
    state: FontPackState,
    inSystem: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirming by remember { mutableStateOf(false) }
    LaunchedEffect(confirming) {
        if (confirming) {
            delay(DELETE_CONFIRM_MS)
            confirming = false
        }
    }
    val size = megabytes(pack.sizeBytes)
    val detail = buildList {
        add(stringResource(packDetail(pack), size))
        if (inSystem) add(stringResource(R.string.fonts_pack_in_system))
        when (state) {
            is FontPackState.Downloading -> add(
                stringResource(
                    R.string.fonts_pack_downloading,
                    (state.bytes * 100 / state.total.coerceAtLeast(1)).toInt(),
                    megabytes(state.bytes),
                    size,
                ),
            )
            is FontPackState.Failed -> {
                add(packError(state.error))
                add(stringResource(R.string.fonts_pack_manual, pack.fileName, pack.url))
            }
            else -> Unit
        }
    }.joinToString("\n")
    ListItem(
        selected = false,
        onClick = {
            when (state) {
                FontPackState.Missing, is FontPackState.Failed -> onDownload()
                is FontPackState.Downloading -> onCancel()
                FontPackState.Installed -> if (confirming) onDelete() else confirming = true
            }
        },
        modifier = modifier
            .widthIn(max = ContentMaxWidth)
            .onFocusChanged { if (!it.isFocused) confirming = false },
        headlineContent = { Text(stringResource(packName(pack)), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(detail) },
        trailingContent = {
            Text(
                stringResource(
                    when (state) {
                        FontPackState.Missing -> R.string.fonts_pack_download
                        is FontPackState.Failed -> R.string.fonts_pack_retry
                        is FontPackState.Downloading -> R.string.fonts_pack_cancel
                        FontPackState.Installed -> if (confirming) R.string.fonts_delete_confirm else R.string.fonts_pack_installed
                    },
                ),
            )
        },
    )
}

@StringRes
private fun packName(pack: FontPack): Int = when (pack) {
    FontPack.SANS_BOLD -> R.string.fonts_pack_sans_bold_name
    FontPack.SERIF -> R.string.fonts_pack_serif_name
}

@StringRes
private fun packDetail(pack: FontPack): Int = when (pack) {
    FontPack.SANS_BOLD -> R.string.fonts_pack_sans_bold_detail
    FontPack.SERIF -> R.string.fonts_pack_serif_detail
}

@Composable
private fun packError(error: FontPackError): String = when (error) {
    FontPackError.NETWORK -> stringResource(R.string.fonts_pack_error_network)
    FontPackError.CHECKSUM -> stringResource(R.string.fonts_pack_error_checksum)
    FontPackError.NO_SPACE -> stringResource(R.string.fonts_pack_error_no_space, megabytes(FontPacks.RESERVE_BYTES))
    FontPackError.STORAGE -> stringResource(R.string.fonts_pack_error_storage)
}

/** 各种风格的缺失字体用什么替代。按确认键展开可选的字体，选完收起。 */
internal fun LazyListScope.rulesSection(
    state: FontsUiState,
    chooser: SubstituteChooser,
    focusMemory: FocusMemory,
    onChoose: (SubtitleFontStyle, String?) -> Unit,
) {
    item { SectionTitle(stringResource(R.string.fonts_rules)) }
    item { Paragraph(stringResource(R.string.fonts_rules_intro)) }
    SubtitleFontStyle.entries.forEach { style ->
        val key = "style/${style.name}"
        item(key = key) {
            ChooserRow(
                key = key,
                chooser = chooser,
                headline = stringResource(styleName(style)),
                supporting = if (style == SubtitleFontStyle.SANS) {
                    stringResource(R.string.fonts_style_sans_detail)
                } else {
                    stringResource(R.string.fonts_style_keywords, keywordSample(style))
                },
                current = styleChoiceLabel(state, style),
                modifier = Modifier.restorableFocus(focusMemory, key = key),
            )
        }
        if (chooser.expanded == key) {
            choiceOptions(
                key = key,
                defaultLabel = { stringResource(R.string.fonts_option_default) },
                defaultDetail = { defaultLabel(state, style) },
                current = state.rules.styles[style],
                state = state,
                focusMemory = focusMemory,
                onChoose = { family ->
                    onChoose(style, family)
                    chooser.chosen(key)
                },
            )
        }
    }
}

/** 最近播放里找不到的字体，可以给它们单独指定替代字体。 */
internal fun LazyListScope.missingSection(
    state: FontsUiState,
    chooser: SubstituteChooser,
    focusMemory: FocusMemory,
    onChoose: (String, String?) -> Unit,
) {
    item { SectionTitle(stringResource(R.string.fonts_missing)) }
    if (state.missing.isEmpty()) {
        item { Paragraph(stringResource(R.string.fonts_missing_empty)) }
        return
    }
    item { Paragraph(stringResource(R.string.fonts_missing_intro)) }
    state.missing.forEach { font ->
        val key = "missing/${font.name.lowercase()}"
        val assigned = state.rules.forFont(font.name)
        val style = SubtitleFontStyle.of(font.name)
        item(key = key) {
            ChooserRow(
                key = key,
                chooser = chooser,
                headline = font.name,
                supporting = stringResource(
                    R.string.fonts_missing_detail,
                    font.item,
                    if (assigned != null) {
                        stringResource(R.string.fonts_missing_assigned)
                    } else {
                        stringResource(R.string.fonts_missing_by_style, stringResource(styleName(style)))
                    },
                ),
                current = assigned?.let { familyLabel(it, state) } ?: resolvedLabel(state, style),
                modifier = Modifier.restorableFocus(focusMemory, key = key),
            )
        }
        if (chooser.expanded == key) {
            choiceOptions(
                key = key,
                defaultLabel = { stringResource(R.string.fonts_option_by_style, stringResource(styleName(style))) },
                defaultDetail = { resolvedLabel(state, style) },
                current = assigned,
                state = state,
                focusMemory = focusMemory,
                onChoose = { family ->
                    onChoose(font.name, family)
                    chooser.chosen(key)
                },
            )
        }
    }
}

@Composable
private fun ChooserRow(
    key: String,
    chooser: SubstituteChooser,
    headline: String,
    supporting: String,
    current: String,
    modifier: Modifier = Modifier,
) {
    val requester = remember { FocusRequester() }
    LaunchedEffect(chooser.refocus) {
        if (chooser.refocus == key) {
            requester.requestFocus()
            chooser.refocus = null
        }
    }
    ListItem(
        selected = chooser.expanded == key,
        onClick = { chooser.toggle(key) },
        modifier = modifier
            .widthIn(max = ContentMaxWidth)
            .focusRequester(requester),
        headlineContent = { Text(headline, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(supporting, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = { Text(current, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}

/** 第一项是默认（或按风格），后面是可选的字体。[current] 为 null 时选中的是第一项。 */
private fun LazyListScope.choiceOptions(
    key: String,
    defaultLabel: @Composable () -> String,
    defaultDetail: @Composable () -> String,
    current: String?,
    state: FontsUiState,
    focusMemory: FocusMemory,
    onChoose: (String?) -> Unit,
) {
    val choices = state.substituteChoices
    // 选过的字体已经删掉了，也列出来，看得到现在选的是什么
    val all = choices + listOfNotNull(current?.takeIf { c -> choices.none { it.equals(c, ignoreCase = true) } })
    item(key = "$key/default") {
        TrackListItem(
            headline = defaultLabel(),
            supporting = defaultDetail(),
            selected = current == null,
            onClick = { onChoose(null) },
            modifier = Modifier
                .padding(start = 32.dp)
                .widthIn(max = ContentMaxWidth - 32.dp)
                .restorableFocus(focusMemory, key = "$key/default"),
        )
    }
    items(all, key = { "$key/font/$it" }) { family ->
        TrackListItem(
            headline = familyLabel(family, state),
            supporting = familySource(family, state),
            selected = current.equals(family, ignoreCase = true),
            onClick = { onChoose(family) },
            modifier = Modifier
                .padding(start = 32.dp)
                .widthIn(max = ContentMaxWidth - 32.dp)
                .restorableFocus(focusMemory, key = "$key/font/$family"),
        )
    }
}

@StringRes
private fun styleName(style: SubtitleFontStyle): Int = when (style) {
    SubtitleFontStyle.SANS -> R.string.fonts_style_sans
    SubtitleFontStyle.SERIF -> R.string.fonts_style_serif
    SubtitleFontStyle.KAI -> R.string.fonts_style_kai
    SubtitleFontStyle.ROUNDED -> R.string.fonts_style_rounded
    SubtitleFontStyle.MONOSPACE -> R.string.fonts_style_monospace
}

/** 前几个关键词，看得出哪些字体名算这种风格。 */
@Composable
private fun keywordSample(style: SubtitleFontStyle): String {
    val shown = style.keywords.take(KEYWORD_SAMPLE)
    val text = shown.joinToString(stringResource(R.string.fonts_list_separator))
    return if (style.keywords.size > shown.size) stringResource(R.string.fonts_style_keywords_more, text) else text
}

/** 风格那一行右边显示的：选了的字体，或者默认用什么。 */
@Composable
private fun styleChoiceLabel(state: FontsUiState, style: SubtitleFontStyle): String =
    state.rules.styles[style]?.let { familyLabel(it, state) }
        ?: stringResource(R.string.fonts_default_value, defaultLabel(state, style))

/** 没选时默认用什么，不带"默认："。 */
@Composable
private fun defaultLabel(state: FontsUiState, style: SubtitleFontStyle): String = when (style) {
    SubtitleFontStyle.SANS -> stringResource(R.string.fonts_default_sans)
    SubtitleFontStyle.SERIF -> stringResource(if (state.serifAvailable) R.string.fonts_default_serif else R.string.fonts_default_serif_missing)
    SubtitleFontStyle.KAI -> stringResource(R.string.fonts_default_kai)
    SubtitleFontStyle.ROUNDED -> stringResource(R.string.fonts_default_rounded)
    SubtitleFontStyle.MONOSPACE -> stringResource(R.string.fonts_default_monospace)
}

/** [style] 风格的缺失字体最后用的字体。 */
@Composable
private fun resolvedLabel(state: FontsUiState, style: SubtitleFontStyle): String =
    resolvedSubstitute(state.rules, style, state.serifAvailable)?.let { familyLabel(it, state) }
        ?: stringResource(R.string.fonts_system_monospace)

@Composable
private fun familyLabel(family: String, state: FontsUiState): String = when {
    family == SubstituteRules.NOTO_SANS_CJK -> stringResource(R.string.fonts_option_noto_sans)
    state.substituteChoices.none { it.equals(family, ignoreCase = true) } -> stringResource(R.string.fonts_choice_gone, family)
    else -> family
}

@Composable
private fun familySource(family: String, state: FontsUiState): String? = when (family) {
    SubstituteRules.NOTO_SANS_CJK -> stringResource(R.string.fonts_source_bundled)
    SubstituteRules.NOTO_SERIF_CJK ->
        stringResource(if (state.packs[FontPack.SERIF] == FontPackState.Installed) R.string.fonts_source_pack else R.string.fonts_source_system)
    else -> if (state.substituteChoices.any { it.equals(family, ignoreCase = true) }) stringResource(R.string.fonts_source_imported) else null
}

private const val KEYWORD_SAMPLE = 6
