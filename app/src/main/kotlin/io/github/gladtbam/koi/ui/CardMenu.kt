package io.github.gladtbam.koi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import kotlinx.coroutines.flow.StateFlow

/** 按住确认键打开的卡片菜单，首页、媒体库、搜索和详情页共用一个，由 [CardMenuPanel] 显示。 */
@Stable
internal class CardMenu(
    private val rewatchedEpisodes: StateFlow<Set<String>>,
    /** 简洁界面里不打开。 */
    private val isSimple: () -> Boolean,
) {
    /** 是给哪张卡片的；没有打开时为 null。 */
    var target by mutableStateOf<CardMenuTarget?>(null)
        private set

    fun open(item: MediaItem, inResumeRow: Boolean = false, inNextUp: Boolean = false, inHistory: Boolean = false) {
        val rewatching = item.id in rewatchedEpisodes.value
        target = CardMenuTarget(item, inResumeRow, inNextUp, inHistory, rewatching)
            .takeIf { !isSimple() && it.actions().isNotEmpty() }
    }

    fun close() {
        target = null
    }
}

/** 换了起点 [root]（换账号、回到选账号）时收起。 */
@Composable
internal fun rememberCardMenu(root: NavKey, viewModel: CardMenuViewModel): CardMenu {
    val effects by rememberUpdatedState(LocalInterfaceEffects.current)
    return remember(root, viewModel) { CardMenu(viewModel.rewatchedEpisodes) { effects.simple } }
}
