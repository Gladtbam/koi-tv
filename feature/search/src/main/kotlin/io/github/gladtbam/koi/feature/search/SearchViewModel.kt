package io.github.gladtbam.koi.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import javax.inject.Inject
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

data class SearchUiState(
    /** [content] 对应的搜索词，已去掉首尾空白。 */
    val query: String = "",
    val content: SearchContent = SearchContent.Idle,
)

sealed interface SearchContent {
    /** 还没输入。 */
    data object Idle : SearchContent

    data object Loading : SearchContent

    data object NoResults : SearchContent

    data class Error(val error: ServerError) : SearchContent

    /** 有结果的分类，按 [SearchCategory] 的顺序，没有结果的分类不列。 */
    data class Results(val rows: List<SearchRow>) : SearchContent
}

data class SearchRow(val category: SearchCategory, val items: List<MediaItem>)

/**
 * 搜索所有媒体库。连续输入时等停下来再搜，按键盘上的搜索键马上搜；
 * 换了搜索词时上一次还没返回的请求直接作废。
 *
 * 各分类同时查询。有一类失败时只是不显示那一类，全都失败才显示错误；
 * 发现令牌失效就删掉本地会话，应用随之回到登录流程。
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val typed = MutableStateFlow("")
    private val submitted = MutableSharedFlow<String>(extraBufferCapacity = 1)

    init {
        viewModelScope.launch {
            merge(
                typed.debounce { if (it.isEmpty()) 0L else DEBOUNCE_MILLIS }.map { Request(it, force = false) },
                submitted.map { Request(it, force = true) },
            )
                // 已经搜过（或正在搜）这个词时，输入停下来不用再搜一次；按搜索键和重试总是重新搜
                .filter { it.force || it.query != _uiState.value.query }
                .collectLatest { search(it.query) }
        }
    }

    /** 输入框的文字变了。 */
    fun onQueryChange(text: String) {
        typed.value = text.trim()
    }

    /** 按了键盘上的搜索键：不等输入停下来，马上搜 [text]。 */
    fun submit(text: String) {
        typed.value = text.trim()
        submitted.tryEmit(typed.value)
    }

    /** 重新搜现在输入框里的词。 */
    fun retry() {
        submitted.tryEmit(typed.value)
    }

    private suspend fun search(query: String) {
        if (query.isEmpty()) {
            _uiState.value = SearchUiState()
            return
        }
        _uiState.value = SearchUiState(query, SearchContent.Loading)
        val session = sessionRepository.activeSession.first() ?: return
        val results = coroutineScope {
            SearchCategory.entries
                .map { category -> category to async { libraryService.search(session, query, category, LIMIT) } }
                .map { (category, call) -> category to call.await() }
        }
        if (results.any { (_, result) -> result is ServerResult.Failure && result.error == ServerError.SESSION_EXPIRED }) {
            sessionRepository.clearActive()
            return
        }
        val rows = results.mapNotNull { (category, result) ->
            (result as? ServerResult.Success)?.value?.takeIf { it.isNotEmpty() }?.let { SearchRow(category, it) }
        }
        val failure = results.firstNotNullOfOrNull { (_, result) -> (result as? ServerResult.Failure)?.error }
        val content = when {
            rows.isNotEmpty() -> SearchContent.Results(rows)
            failure != null -> SearchContent.Error(failure)
            else -> SearchContent.NoResults
        }
        _uiState.value = SearchUiState(query, content)
    }

    private data class Request(val query: String, val force: Boolean)

    internal companion object {
        /** 停止输入多久后开始搜。电视上打字慢，太短会每个字都搜一次。 */
        const val DEBOUNCE_MILLIS = 600L

        /** 每一类最多显示的条数。 */
        const val LIMIT = 24
    }
}
