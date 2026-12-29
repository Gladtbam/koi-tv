package io.github.gladtbam.koi.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class SearchUiState(
    /** [content] 对应的搜索词，已去掉首尾空白。 */
    val query: String = "",
    val content: SearchContent = SearchContent.Idle,
    /** 其他服务器上的结果，一台一组，没有结果的不列。比当前账号的晚出来，搜一台显示一台。 */
    val others: List<OtherServerResults> = emptyList(),
)

private val SearchUiState.hasResults: Boolean get() = content is SearchContent.Results || others.isNotEmpty()

sealed interface SearchContent {
    /** 还没输入。 */
    data object Idle : SearchContent

    data object Loading : SearchContent

    data object NoResults : SearchContent

    data class Error(val error: ServerError) : SearchContent

    /** 有结果的分类，按 [SearchCategory] 的顺序，没有结果的分类不列。[people] 是名字匹配的演职人员，排在最后一行。 */
    data class Results(val rows: List<SearchRow>, val people: List<Person> = emptyList()) : SearchContent
}

data class SearchRow(val category: SearchCategory, val items: List<MediaItem>)

/** 在 [serverName] 上登录的账号 [account]（会话的 key）搜到的。 */
data class OtherServerResults(val account: String, val serverName: String, val rows: List<SearchRow>)

/**
 * 搜索所有媒体库。连续输入时等停下来再搜，按键盘上的搜索键马上搜；
 * 换了搜索词时上一次还没返回的请求直接作废。
 *
 * 各分类同时查询。有一类失败时只是不显示那一类，全都失败才显示错误；
 * 发现令牌失效就删掉本地会话，应用随之回到登录流程。
 *
 * 搜索词像拼音首字母时（见 [InitialsSearch]），同时用名称表按首字母找，找到的排在服务器结果前面。
 * 名称表第一次用到时才读，之后在这个页面里一直用；读失败时只是没有首字母的结果，下次搜索再读。
 *
 * 还登录了别的服务器时一起搜，结果排在当前账号的下面，见 [OtherAccounts]；出错的不显示，也不影响当前账号。
 *
 * 搜索历史只记真正要找的词：按搜索键（或语音、重新搜历史里的词）搜到了东西，或者打开了某个结果。
 * 边打字边搜的半截词不记。
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    private val indexBuilder: InitialsIndexBuilder,
    private val searchHistory: SearchHistoryRepository,
    private val otherAccounts: OtherAccounts,
    private val phoneInput: SearchInputServer,
    playbackEvents: PlaybackEvents,
    localNetwork: LocalNetworkAccess,
) : ViewModel() {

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
    private val submitted = MutableSharedFlow<String>(extraBufferCapacity = 1)

    /** 看完或标记了某一项后在后台重新搜，见 [refresh]。 */
    private var refreshJob: Job? = null

    /** 各账号的名称表，键是会话的 key。放在 viewModelScope 里读，搜索词变了、这次搜索作废时也不中断。 */
    private val nameIndexes = mutableMapOf<String, Pair<Session, Deferred<List<IndexedName>?>>>()

    init {
        viewModelScope.launch {
            merge(
                typed.debounce { if (it.isEmpty()) 0L else DEBOUNCE_MILLIS }.map { Request(it, force = false) },
                submitted.map { Request(it, force = true) },
            )
                // 已经搜过（或正在搜）这个词时，输入停下来不用再搜一次；按搜索键和重试总是重新搜
                .filter { it.force || it.query != _uiState.value.query }
                .collectLatest {
                    refreshJob?.cancel()
                    search(it.query)
                    if (it.force && _uiState.value.hasResults) record(it.query)
                }
        }
        viewModelScope.launch {
            playbackEvents.refreshOnChange(_uiState) {
                refreshJob?.cancel()
                refreshJob = viewModelScope.launch { refresh() }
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
        submitted.tryEmit(typed.value)
    }

    /** 重新搜现在输入框里的词。 */
    fun retry() {
        submitted.tryEmit(typed.value)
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

    /**
     * 在后台重新搜一次现在的词，结果卡片上的进度和看过标记跟着更新；搜不到或出错时保留现在的结果。
     * 和 [search] 分开：别的服务器还没搜完时不能打断它。变的是当前账号的观看记录，别的服务器上的和人物不用重新搜。
     */
    private suspend fun refresh() {
        val before = _uiState.value
        val shown = before.content as? SearchContent.Results ?: return
        val session = sessionRepository.activeSession.first() ?: return
        val found = search(session, before.query)
        if (found.failure == ServerError.SESSION_EXPIRED) {
            sessionRepository.expire(session)
        } else if (found.rows.isNotEmpty() || found.failure == null) {
            // 搜到的都刚从服务器上删掉了，就一个也没有
            val nothing = found.rows.isEmpty() && shown.people.isEmpty()
            val content = if (nothing) SearchContent.NoResults else shown.copy(rows = found.rows)
            _uiState.update { if (it.query == before.query) it.copy(content = content) else it }
        }
    }

    private suspend fun search(query: String) {
        if (query.isEmpty()) {
            _uiState.value = SearchUiState()
            return
        }
        _uiState.value = SearchUiState(query, SearchContent.Loading)
        val session = sessionRepository.activeSession.first() ?: return
        coroutineScope {
            launch { searchOthers(session, query) }
            val matchingPeople = async { searchPeople(session, query) }
            val found = search(session, query)
            if (found.failure == ServerError.SESSION_EXPIRED) {
                sessionRepository.expire(session)
                coroutineContext.cancelChildren()
                return@coroutineScope
            }
            // 只是多出来的一行，不为它一直等。之后再补上会把别的服务器的结果往下推
            val people = withTimeoutOrNull(PEOPLE_WAIT_MS) { matchingPeople.await() }.orEmpty()
            matchingPeople.cancel()
            val content = when {
                found.rows.isNotEmpty() || people.isNotEmpty() -> SearchContent.Results(found.rows, people)
                found.failure != null -> SearchContent.Error(found.failure)
                else -> SearchContent.NoResults
            }
            _uiState.update { it.copy(query = query, content = content) }
        }
    }

    /**
     * 名字匹配的演职人员。只是多出来的一行，搜不到、出错时都当作没有；令牌真的失效时，同时搜的各个分类也会报。
     *
     * 只搜当前账号：每台服务器都要多一个请求，而同一位演员哪台上都有，多半只是重复。
     */
    private suspend fun searchPeople(session: Session, query: String): List<Person> =
        (libraryService.searchPeople(session, query, LIMIT) as? ServerResult.Success)?.value.orEmpty()
            .distinctBy { it.id }

    /** 同时搜其他服务器，搜完一台显示一台。 */
    private suspend fun searchOthers(session: Session, query: String) = coroutineScope {
        otherAccounts.searchable(session).collect { other ->
            launch {
                val rows = search(other, query).rows
                if (rows.isEmpty()) return@launch
                val results = OtherServerResults(other.key, other.server.name, rows)
                // 按服务器名排，不按哪台先回来，每次搜顺序都一样
                _uiState.update { state -> state.copy(others = (state.others + results).sortedBy { it.serverName }) }
            }
        }
    }

    /** 一个账号的搜索结果。[failure] 是第一个出错的分类的错误，令牌失效时一定是 [ServerError.SESSION_EXPIRED]。 */
    private class Found(val rows: List<SearchRow>, val failure: ServerError?)

    private suspend fun search(session: Session, query: String): Found = coroutineScope {
        val initials = if (InitialsSearch.accepts(query)) async { initialsMatches(session, query) } else null
        val fromServer = SearchCategory.entries
            .map { category -> category to async { libraryService.search(session, query, category, LIMIT) } }
            .map { (category, call) -> category to call.await() }
        val byInitials = initials?.await().orEmpty()
        val rows = fromServer.mapNotNull { (category, result) ->
            (byInitials[category].orEmpty() + (result as? ServerResult.Success)?.value.orEmpty())
                .distinctBy { it.id }
                .take(LIMIT)
                .takeIf { it.isNotEmpty() }
                ?.let { SearchRow(category, it) }
        }
        val errors = fromServer.mapNotNull { (_, result) -> (result as? ServerResult.Failure)?.error }
        Found(rows, errors.firstOrNull { it == ServerError.SESSION_EXPIRED } ?: errors.firstOrNull())
    }

    /** 按首字母找到的条目，按分类；没有找到或者出错时为空。 */
    private suspend fun initialsMatches(session: Session, query: String): Map<SearchCategory, List<MediaItem>> {
        val index = nameIndex(session) ?: return emptyMap()
        val ids = InitialsSearch.match(index, query, LIMIT)
        if (ids.isEmpty()) return emptyMap()
        val items = (libraryService.itemsByIds(session, ids.values.flatten()) as? ServerResult.Success)?.value
            ?: return emptyMap()
        val byId = items.associateBy { it.id }
        return ids.mapValues { (_, categoryIds) -> categoryIds.mapNotNull(byId::get) }
    }

    private suspend fun nameIndex(session: Session): List<IndexedName>? {
        val loading = nameIndexes[session.key]?.takeIf { it.first == session }?.second
            ?: viewModelScope.async {
                when (val result = libraryService.searchNames(session)) {
                    is ServerResult.Success -> indexBuilder.build(result.value)
                    is ServerResult.Failure -> null
                }
            }.also { nameIndexes[session.key] = session to it }
        val index = loading.await()
        // 读失败了，下次搜索再读
        if (index == null && nameIndexes[session.key]?.second === loading) nameIndexes -= session.key
        return index
    }

    private data class Request(val query: String, val force: Boolean)

    internal companion object {
        /** 停止输入多久后开始搜。电视上打字慢，太短会每个字都搜一次。 */
        const val DEBOUNCE_MILLIS = 600L

        /** 每一类最多显示的条数。 */
        const val LIMIT = 24

        /** 别的都搜好了还没搜到演职人员时，再等这么久。平时一两百毫秒就有。 */
        const val PEOPLE_WAIT_MS = 1_500L
    }
}
