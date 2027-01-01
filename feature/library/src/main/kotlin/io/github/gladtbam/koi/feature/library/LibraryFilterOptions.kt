package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 这类媒体库能不能按类型、年份等筛选：电影库和剧集库的才有意义，按文件夹浏览时一层里的和整个库的对不上。 */
internal val BrowseKind.hasFilterOptions: Boolean get() = this == BrowseKind.MOVIES || this == BrowseKind.TV_SHOWS

/** 媒体库里有哪些类型、年份等，给筛选面板用。 */
internal class LibraryFilterOptions(
    private val scope: CoroutineScope,
    private val sessions: SessionRepository,
    private val libraryService: MediaLibraryService,
    private val parentId: String,
    private val kind: BrowseKind,
    private val uiState: MutableStateFlow<LibraryUiState>,
    /** 等上次选的排序和筛选读出来。 */
    private val restored: suspend () -> Unit,
    /** 去掉媒体库里已经没有的条件，重新列出内容。 */
    private val onMissing: ((BrowseFilter) -> BrowseFilter) -> Unit,
) {
    private var job: Job? = null

    /** 读过了就不再读；上次没读到的再读一次。 */
    fun load() {
        if (!kind.hasFilterOptions || uiState.value.filterOptions != null || job?.isActive == true) return
        uiState.update { it.copy(filterOptionsFailed = false) }
        job = scope.launch {
            val session = sessions.activeSession.first() ?: return@launch
            when (val result = libraryService.filterOptions(session, parentId, kind)) {
                is ServerResult.Failure -> uiState.update { it.copy(filterOptionsFailed = true) }
                is ServerResult.Success -> {
                    restored()
                    uiState.update { it.copy(filterOptions = result.value.withChosen(it.filter)) }
                    onMissing { result.value.withoutMissing(it, kind) }
                }
            }
        }
    }
}
