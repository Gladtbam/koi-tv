package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.data.AudioLanguageChoice
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.ui.languageName

/** 筛选面板里的“音轨语言”。[codes] 是服务器上出现过的代码，没有时（服务器不能按它筛选）不列这一行。 */
internal fun LazyListScope.audioLanguageItem(
    filter: BrowseFilter,
    codes: List<String>,
    onChange: ((BrowseFilter) -> BrowseFilter) -> Unit,
) {
    if (codes.isEmpty()) return
    item(key = "audioLanguage") {
        val interfaceLanguage = LocalConfiguration.current.locales[0].toLanguageTag()
        // 没标语言的、认不出的代码叫不出名字，不列
        val choices = remember(codes, interfaceLanguage) { AudioLanguageChoice.of(codes, interfaceLanguage) }
            .filter { languageName(it.code) != null }
        val all = stringResource(R.string.library_filter_all)
        FilterRow(
            title = stringResource(R.string.library_filter_audio_language),
            options = listOf(null) + choices,
            selected = choices.firstOrNull { it.matches(filter.audioLanguages) },
            label = { choice -> choice?.let { languageName(it.code) } ?: all },
            onSelect = { choice -> onChange { it.copy(audioLanguages = choice?.codes.orEmpty()) } },
        )
    }
}

/** 选好的音轨语言写成一段，比如“日语音轨”；没按它筛选时为 null。 */
@Composable
internal fun audioLanguageText(filter: BrowseFilter): String? =
    filter.audioLanguages.firstNotNullOfOrNull { languageName(it) }
        ?.let { stringResource(R.string.library_filter_audio_in, it) }
