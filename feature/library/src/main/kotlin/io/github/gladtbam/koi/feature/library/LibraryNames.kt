package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseName
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 列 [kind] 的页面上，字母跳转栏用的全部名称，只在按名称排序时读。[browseNames] 按现在的排序和筛选读一遍。 */
internal class LibraryNames(
    private val kind: BrowseKind,
    private val scope: CoroutineScope,
    private val builder: JumpIndexBuilder,
    private val uiState: MutableStateFlow<LibraryUiState>,
    private val browseNames: suspend (Session, LibraryView) -> ServerResult<List<BrowseName>>,
) {
    private var job: Job? = null

    /** 等 [after] 读完再读，建好跳转栏；读不到就不显示跳转栏，不影响浏览。 */
    fun load(sessions: SessionRepository, after: Job? = null) {
        job?.cancel()
        val view = uiState.value.view
        if (view.sort != BrowseSort.NAME) return
        job = scope.launch {
            after?.join()
            val session = sessions.activeSession.first() ?: return@launch
            val result = browseNames(session, view)
            if (result !is ServerResult.Success) return@launch
            val names = result.value
            val index = builder.build(names, view.reversed, foldersFirst = view.kindOf(kind) == BrowseKind.FOLDER)
                .takeIf { names.size >= MIN_JUMP_ITEMS && it.targets.size >= 2 }
            uiState.update { state -> if (state.view == view) state.copy(jumpIndex = index) else state }
        }
    }

    private companion object {
        /** 少于这么多项时不显示跳转栏，大约 5 行海报，滚一滚就到了。 */
        const val MIN_JUMP_ITEMS = 30
    }
}
