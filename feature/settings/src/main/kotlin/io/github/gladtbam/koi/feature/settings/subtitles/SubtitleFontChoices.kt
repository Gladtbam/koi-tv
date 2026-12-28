package io.github.gladtbam.koi.feature.settings.subtitles

import io.github.gladtbam.koi.core.data.fonts.FontPackState
import io.github.gladtbam.koi.core.data.fonts.FontPacks
import io.github.gladtbam.koi.core.data.fonts.ImportedFonts
import io.github.gladtbam.koi.core.fonts.FontDirs
import io.github.gladtbam.koi.core.fonts.FontPack
import io.github.gladtbam.koi.feature.settings.fonts.substituteChoices
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart

/** 文字字幕可以选哪些字体：[families] 是字体名，第一个是内置的，和缺字体时能选的一样。 */
class SubtitleFontChoices internal constructor(val families: Flow<List<String>>) {

    @Inject
    constructor(imported: ImportedFonts, packs: FontPacks) : this(
        combine(imported.fonts.filterNotNull(), packs.states) { fonts, states ->
            substituteChoices(states[FontPack.SERIF] == FontPackState.Installed || FontDirs.systemHasSerifCjk(), fonts)
        }.onStart { imported.refresh() }.flowOn(Dispatchers.IO),
    )
}
