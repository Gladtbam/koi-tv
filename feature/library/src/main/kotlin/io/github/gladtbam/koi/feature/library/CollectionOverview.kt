package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.ItemLibrary
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.Overview
import io.github.gladtbam.koi.core.ui.OverviewPart
import io.github.gladtbam.koi.core.ui.restorableFocus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 服务器上写的合集简介。媒体库没有简介，不读；读不到、没写时 [text] 为 null，不影响浏览。 */
internal class CollectionOverview(
    private val scope: CoroutineScope,
    private val sessions: SessionRepository,
    private val library: ItemLibrary,
    private val parentId: String,
    kind: BrowseKind,
    facet: TitleFacet?,
) {
    private val loaded = MutableStateFlow<String?>(null)
    val text: StateFlow<String?> = loaded

    /** 还要读：是合集，而且没有读成功过。 */
    private var wanted = kind == BrowseKind.FOLDER && facet == null
    private var job: Job? = null

    /** 每次读内容时调用：上次没读到的再读一遍。 */
    fun load() {
        if (!wanted || job?.isActive == true) return
        job = scope.launch {
            val session = sessions.activeSession.first() ?: return@launch
            val result = library.itemDetail(session, parentId)
            if (result !is ServerResult.Success) return@launch
            wanted = false
            loaded.value = result.value.overview?.trim()?.ifEmpty { null }
        }
    }
}

/** 标题下面的合集简介，最多两行，放不下时移上去按确认键看全文。[acceptsFocus] 为 false 时焦点不经过它。 */
@Composable
internal fun CollectionOverviewText(text: String, title: String, focusMemory: FocusMemory, acceptsFocus: Boolean) = Box(
    modifier = Modifier
        .padding(horizontal = KoiDimens.SafeAreaHorizontal)
        .padding(bottom = 12.dp)
        .widthIn(max = MaxWidth),
) {
    Overview(
        text = text,
        title = title,
        parts = listOf(OverviewPart(null, text)),
        maxLines = 2,
        modifier = Modifier
            .focusProperties { canFocus = acceptsFocus }
            .restorableFocus(memory = focusMemory, key = "overview"),
    )
}

/** 一行太长，坐得远时容易看错行。 */
private val MaxWidth = 720.dp
