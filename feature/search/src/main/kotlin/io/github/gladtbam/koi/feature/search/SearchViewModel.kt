package io.github.gladtbam.koi.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.OtherAccounts
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.SearchHistoryRepository
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.lan.LanPageController
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.search.PhoneQuery
import io.github.gladtbam.koi.core.data.search.SearchInputServer
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.MediaLibraryService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 搜索所有媒体库，或者其中一个。连续输入时等停下来再搜，按键盘上的搜索键马上搜；
 * 换了搜索词时上一次还没返回的请求直接作废。
 *
 * 怎么搜见 [SearchRun]。
 *
 * 搜索历史只记真正要找的词：按搜索键（或语音、重新搜历史里的词）搜到了东西，或者打开了某个结果。
 * 边打字边搜的半截词不记。
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = SearchViewModel.Factory::class)
class SearchViewModel @AssistedInject constructor(
    /** 只搜这个媒体库；为 null 时搜全部。 */
    @Assisted private val libraryId: String?,
    /** 那个媒体库列的是什么；搜全部时是所有电影和剧集。 */
    @Assisted private val kind: BrowseKind,
    private val sessionRepository: SessionRepository,
    libraryService: MediaLibraryService,
    indexBuilder: PinyinIndexBuilder,
    private val searchHistory: SearchHistoryRepository,
    private val otherAccounts: OtherAccounts,
    private val phoneInput: SearchInputServer,
    playbackEvents: PlaybackEvents,
    localNetwork: LocalNetworkAccess,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(libraryId: String?, kind: BrowseKind): SearchViewModel
    }

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    /** 当前账号最近搜过的词，最近的在前。 */
    val history: StateFlow<List<String>> = sessionRepository.activeSession
        .flatMapLatest { session -> session?.let { searchHistory.history(it.key) } ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val phoneInputPage = LanPageController(phoneInput, localNetwork, viewModelScope, mayAsk = false)

    /** 在手机上输入用的局域网网页，只在搜索页显示时开着。 */
    val phonePage: StateFlow<LanPageState> = phoneInputPage.state

    /** 手机上输入的内容。 */
    val phoneQueries: SharedFlow<PhoneQuery> = phoneInput.queries

    private val typed = MutableStateFlow("")
    private val submitted = MutableSharedFlow<Request>(extraBufferCapacity = 1)

    /** 看完或标记了某一项后在后台重新搜，见 [SearchRun.refresh]。 */
    private var refreshJob: Job? = null

    private val facets = FacetSearch(viewModelScope, libraryService, indexBuilder, libraryId, kind)
    private val run = SearchRun(
        AccountSearch(viewModelScope, libraryService, indexBuilder, libraryId),
        facets,
        sessionRepository,
        otherAccounts.takeIf { libraryId == null },
        _uiState,
    )

    init {
        viewModelScope.launch { sessionRepository.activeSession.first()?.let { facets.prepare(it) } }
        viewModelScope.launch {
            merge(
                typed.debounce { if (it.isEmpty()) 0L else DEBOUNCE_MILLIS }.map { Request(it, force = false) },
                submitted,
            )
                // 已经搜过（或正在搜）这个词时，输入停下来不用再搜一次；按搜索键和重试总是重新搜
                .filter { it.force || it.query != _uiState.value.query }
                .collectLatest {
                    refreshJob?.cancel()
                    run.search(it.query)
                    if (it.record && _uiState.value.hasResults) record(it.query)
                }
        }
        viewModelScope.launch {
            playbackEvents.refreshOnChange(_uiState) {
                refreshJob?.cancel()
                refreshJob = viewModelScope.launch { run.refresh() }
            }
        }
    }

    fun startPhoneInput() = phoneInputPage.start()

    fun stopPhoneInput() = phoneInputPage.stop()

    override fun onCleared() = phoneInputPage.stop()

    /** 输入框的文字变了。 */
    fun onQueryChange(text: String) {
        phoneInput.current = text
        typed.value = text.trim()
    }

    /** 按了键盘上的搜索键：不等输入停下来，马上搜 [text]。 */
    fun submit(text: String) {
        typed.value = text.trim()
        submitted.tryEmit(Request(typed.value, force = true))
    }

    /** 重新搜现在输入框里的词。[byUser] 为 false 时是重新连上后自己搜的，词可能只打了一半，不记进历史。 */
    fun retry(byUser: Boolean = true) {
        facets.retryFailed()
        submitted.tryEmit(Request(typed.value, force = true, record = byUser))
    }

    /** 打开了一个搜索结果：说明要找的就是这个词。 */
    fun onResultOpened() {
        val query = _uiState.value.query
        viewModelScope.launch { record(query) }
    }

    /** 改用在另一台服务器上登录的账号 [account]。 */
    fun switchTo(account: String) = otherAccounts.switchTo(account)

    fun clearHistory() {
        viewModelScope.launch { sessionRepository.activeSession.first()?.let { searchHistory.clear(it.key) } }
    }

    private suspend fun record(query: String) {
        sessionRepository.activeSession.first()?.let { searchHistory.record(it.key, query) }
    }

    private data class Request(val query: String, val force: Boolean, val record: Boolean = force)

    internal companion object {
        /** 停止输入多久后开始搜。电视上打字慢，太短会每个字都搜一次。 */
        const val DEBOUNCE_MILLIS = 600L
    }
}
