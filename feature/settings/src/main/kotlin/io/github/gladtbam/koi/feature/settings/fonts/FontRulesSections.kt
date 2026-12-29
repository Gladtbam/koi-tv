package io.github.gladtbam.koi.feature.settings.fonts

import androidx.annotation.StringRes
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.fonts.FontPackError
import io.github.gladtbam.koi.core.data.fonts.FontPackState
import io.github.gladtbam.koi.core.data.fonts.FontPacks
import io.github.gladtbam.koi.core.fonts.FontPack
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.spokenProgress
import io.github.gladtbam.koi.core.ui.spokenWhenChanged
import io.github.gladtbam.koi.feature.settings.ContentMaxWidth
import io.github.gladtbam.koi.feature.settings.Paragraph
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SectionTitle
import kotlinx.coroutines.delay

internal fun LazyListScope.packsSection(
    state: FontsUiState,
    focusMemory: FocusMemory,
    onDownload: (FontPack) -> Unit,
    onCancel: (FontPack) -> Unit,
    onDelete: (FontPack) -> Unit,
) {
    item { SectionTitle(stringResource(R.string.fonts_packs)) }
    item { Paragraph(stringResource(R.string.fonts_packs_intro)) }
    items(FontPack.entries, key = ::packKey) { pack ->
        PackRow(
            pack = pack,
            state = state.packs[pack] ?: FontPackState.Missing,
            inSystem = pack == FontPack.SERIF && state.systemHasSerif,
            onDownload = { onDownload(pack) },
            onCancel = { onCancel(pack) },
            onDelete = { onDelete(pack) },
            modifier = Modifier.restorableFocus(focusMemory, key = packKey(pack)),
        )
    }
}

internal fun packKey(pack: FontPack) = "pack/${pack.name}"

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
    val confirm = if (confirming) stringResource(R.string.fonts_delete_confirm) else null
    val size = megabytes(pack.sizeBytes)
    // 按下以后焦点不动，读屏自己不会念开始下载、下到哪了、下好了还是出错
    val percent = if (state is FontPackState.Downloading) {
        (state.bytes * 100 / state.total.coerceAtLeast(1)).toInt()
    } else {
        0
    }
    val status = when (state) {
        FontPackState.Missing -> null
        is FontPackState.Downloading -> stringResource(
            R.string.fonts_pack_downloading,
            percent,
            megabytes(state.bytes),
            size,
        )
        is FontPackState.Failed -> packError(state.error)
        FontPackState.Installed -> stringResource(R.string.fonts_pack_installed)
    }
    val detail = buildList {
        add(stringResource(packDetail(pack), size))
        if (inSystem) add(stringResource(R.string.fonts_pack_in_system))
        if (state !is FontPackState.Installed) status?.let(::add)
        if (state is FontPackState.Failed) add(stringResource(R.string.fonts_pack_manual, pack.fileName, pack.url))
    }.joinToString("\n")
    ActionListItem(
        onClick = {
            when (state) {
                FontPackState.Missing, is FontPackState.Failed -> onDownload()
                is FontPackState.Downloading -> onCancel()
                FontPackState.Installed -> if (confirming) onDelete() else confirming = true
            }
        },
        modifier = modifier
            .widthIn(max = ContentMaxWidth)
            .onFocusChanged { if (!it.isFocused) confirming = false }
            .spokenNow(confirm)
            // 取消下载、删掉以后念“按确认键下载”
            .spokenWhenChanged(
                spokenProgress(state::class, percent, status ?: stringResource(R.string.fonts_pack_download)),
            ),
        headlineContent = { Text(stringResource(packName(pack)), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(detail) },
        trailingContent = {
            Text(
                when (state) {
                    FontPackState.Missing -> stringResource(R.string.fonts_pack_download)
                    is FontPackState.Failed -> stringResource(R.string.fonts_pack_retry)
                    is FontPackState.Downloading -> stringResource(R.string.fonts_pack_cancel)
                    FontPackState.Installed -> confirm ?: stringResource(R.string.fonts_pack_installed)
                },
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

/** 各种风格的缺失字体用什么替代。按确认键从右侧弹出可选的字体。 */
internal fun LazyListScope.rulesSection(
    state: FontsUiState,
    focusMemory: FocusMemory,
    onChoose: (SubtitleFontStyle, String?) -> Unit,
) {
    item { SectionTitle(stringResource(R.string.fonts_rules)) }
    item { Paragraph(stringResource(R.string.fonts_rules_intro)) }
    SubtitleFontStyle.entries.forEach { style ->
        val key = "style/${style.name}"
        item(key = key) {
            val detail = if (style == SubtitleFontStyle.SANS) {
                stringResource(R.string.fonts_style_sans_detail)
            } else {
                stringResource(R.string.fonts_style_keywords, keywordSample(style))
            }
            SubstituteRow(
                title = stringResource(styleName(style)),
                detail = detail,
                value = styleChoiceLabel(state, style),
                current = state.rules.styles[style],
                state = state,
                defaultLabel = { stringResource(R.string.fonts_option_default) },
                defaultDetail = { defaultLabel(state, style) },
                onChoose = { family -> onChoose(style, family) },
                modifier = Modifier.restorableFocus(focusMemory, key = key),
            )
        }
    }
}

/** 最近播放里找不到的字体，可以给它们单独指定替代字体。 */
internal fun LazyListScope.missingSection(
    state: FontsUiState,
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
            SubstituteRow(
                title = font.name,
                detail = stringResource(
                    R.string.fonts_missing_detail,
                    font.item,
                    if (assigned != null) {
                        stringResource(R.string.fonts_missing_assigned)
                    } else {
                        stringResource(R.string.fonts_missing_by_style, stringResource(styleName(style)))
                    },
                ),
                value = assigned?.let { familyLabel(it, state) } ?: resolvedLabel(state, style),
                current = assigned,
                state = state,
                defaultLabel = { stringResource(R.string.fonts_option_by_style, stringResource(styleName(style))) },
                defaultDetail = { resolvedLabel(state, style) },
                onChoose = { family -> onChoose(font.name, family) },
                modifier = Modifier.restorableFocus(focusMemory, key = key),
            )
        }
    }
}

/**
 * 一行替代规则，按下从右侧弹出可选的字体：第一项是默认（或按风格），后面是可选的字体。
 * [current] 为 null 时选中的是第一项。选过的字体已经删掉了也列出来，看得到现在选的是什么。
 */
@Composable
private fun SubstituteRow(
    title: String,
    detail: String,
    value: String,
    current: String?,
    state: FontsUiState,
    defaultLabel: @Composable () -> String,
    defaultDetail: @Composable () -> String,
    onChoose: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val choices = state.substituteChoices
    val options: List<String?> = listOf(null) + choices +
        listOfNotNull(current?.takeIf { c -> choices.none { it.equals(c, ignoreCase = true) } })
    ChoiceSettingRow(
        title = title,
        value = value,
        options = options,
        isSelected = { option -> if (option == null) current == null else current.equals(option, ignoreCase = true) },
        label = { option -> if (option == null) defaultLabel() else familyLabel(option, state) },
        optionDetail = { option -> if (option == null) defaultDetail() else familySource(option, state) },
        onSelect = onChoose,
        detail = detail,
        panelDescription = detail,
        modifier = modifier.widthIn(max = ContentMaxWidth),
    )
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
    SubtitleFontStyle.SERIF -> stringResource(
        if (state.serifAvailable) R.string.fonts_default_serif else R.string.fonts_default_serif_missing,
    )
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
    state.substituteChoices.none {
        it.equals(family, ignoreCase = true)
    } -> stringResource(R.string.fonts_choice_gone, family)
    else -> family
}

@Composable
private fun familySource(family: String, state: FontsUiState): String? = when (family) {
    SubstituteRules.NOTO_SANS_CJK -> stringResource(R.string.fonts_source_bundled)
    SubstituteRules.NOTO_SERIF_CJK ->
        stringResource(
            if (state.packs[FontPack.SERIF] == FontPackState.Installed) {
                R.string.fonts_source_pack
            } else {
                R.string.fonts_source_system
            },
        )
    else -> if (state.substituteChoices.any {
            it.equals(family, ignoreCase = true)
        }
    ) {
        stringResource(R.string.fonts_source_imported)
    } else {
        null
    }
}

private const val KEYWORD_SAMPLE = 6
