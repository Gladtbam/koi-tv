package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.data.OtherAccounts
import io.github.gladtbam.koi.core.data.SearchHistoryRepository
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseQuery
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.SearchName
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

fun item(id: String, type: MediaType = MediaType.MOVIE) = MediaItem(id = id, type = type, name = "条目 $id")

class FakeOtherAccounts : OtherAccounts by unused() {
    var sessions: List<Session> = emptyList()

    /** 过这么久才准备好，比如还在选地址。 */
    var readyAfterMillis = 0L

    override fun searchable(current: Session): Flow<Session> = sessions.asFlow().onStart { delay(readyAfterMillis) }
}

/**
 * 按搜索词和分类返回 [results] 里的结果，没有的返回空列表；[failures] 里有的分类返回失败。
 * 每次请求记在 [requests] 里。
 *
 * 演职人员按搜索词从 [people] 里取，[peopleFailure] 不为空时失败；搜过的账号和词记在 [peopleRequests] 里。
 *
 * 名称表是 [names]，[namesFailure] 不为空时读名称表失败；按 id 取条目时从 [itemsById] 里取。
 */
class FakeMediaLibraryService : MediaLibraryService by unused() {
    val results = mutableMapOf<Pair<String, SearchCategory>, List<MediaItem>>()
    val failures = mutableMapOf<SearchCategory, ServerError>()

    /** 其他账号的结果和错误，键是会话的 key；[results] 和 [failures] 只给 [testSession] 用。 */
    val resultsBySession = mutableMapOf<String, Map<Pair<String, SearchCategory>, List<MediaItem>>>()
    val failuresBySession = mutableMapOf<String, ServerError>()
    val requests = mutableListOf<Pair<String, SearchCategory>>()

    /** 搜过、读过名称表的媒体库，null 是全部。 */
    val libraries = mutableSetOf<String?>()

    val people = mutableMapOf<String, List<Person>>()
    var peopleFailure: ServerError? = null
    var peopleAfterMillis = 0L
    val peopleRequests = mutableListOf<Pair<String, String>>()

    var names: List<SearchName> = emptyList()
    var namesFailure: ServerError? = null
    var nameRequests = 0
    val itemsById = mutableMapOf<String, MediaItem>()
    val idRequests = mutableListOf<List<String>>()

    override suspend fun searchNames(session: Session, libraryId: String?): ServerResult<List<SearchName>> {
        nameRequests++
        libraries += libraryId
        namesFailure?.let { return ServerResult.Failure(it) }
        return ServerResult.Success(names)
    }

    /** 类型、制作公司和标签；为 null 时读取失败，错误是 [facetsFailure]；每一种过 [facetsAfterMillis] 才读到。 */
    var facets: List<TitleFacet>? = emptyList()
    var facetsFailure = ServerError.NO_RESPONSE
    var facetsAfterMillis = 0L
    val facetRequests = mutableListOf<Triple<TitleFacet.Kind, String?, BrowseKind>>()

    override suspend fun searchFacets(
        session: Session,
        type: TitleFacet.Kind,
        libraryId: String?,
        kind: BrowseKind,
    ): ServerResult<List<TitleFacet>> {
        facetRequests += Triple(type, libraryId, kind)
        delay(facetsAfterMillis)
        return facets?.let { all -> ServerResult.Success(all.filter { it.kind == type }) }
            ?: ServerResult.Failure(facetsFailure)
    }

    override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> {
        idRequests += ids
        return ServerResult.Success(ids.mapNotNull(itemsById::get))
    }

    override suspend fun searchPeople(session: Session, query: String, limit: Int): ServerResult<List<Person>> {
        peopleRequests += session.key to query
        delay(peopleAfterMillis)
        peopleFailure?.let { return ServerResult.Failure(it) }
        return ServerResult.Success(people[query].orEmpty())
    }

    override suspend fun search(
        session: Session,
        query: String,
        category: SearchCategory,
        limit: Int,
        libraryId: String?,
    ): ServerResult<List<MediaItem>> {
        libraries += libraryId
        if (session.key != testSession.key) {
            failuresBySession[session.key]?.let { return ServerResult.Failure(it) }
            return ServerResult.Success(resultsBySession[session.key]?.get(query to category).orEmpty())
        }
        requests += query to category
        failures[category]?.let { return ServerResult.Failure(it) }
        return ServerResult.Success(results[query to category].orEmpty())
    }

    /** 搜过的词，按顺序，每个词只记一次。 */
    val searchedQueries: List<String> get() = requests.map { it.first }.distinct()

    override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> =
        error("搜索页用不到")

    override suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("搜索页用不到")
    override suspend fun browse(
        session: Session,
        query: BrowseQuery,
        startIndex: Int,
        limit: Int,
        details: Boolean,
    ): ServerResult<ItemPage> = error("搜索页用不到")

    override suspend fun latestItems(
        session: Session,
        library: MediaLibrary,
        limit: Int,
    ): ServerResult<List<MediaItem>> = error("搜索页用不到")
    override suspend fun seasons(session: Session, seriesId: String): ServerResult<List<MediaItem>> = error("搜索页用不到")
    override suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?> = error("搜索页用不到")
}

/** 直接在当前线程算缩写和拼音，测试里不切线程。名称用拉丁字母写，一个词当作一个字。 */
class DirectIndexBuilder : PinyinIndexBuilder() {
    override suspend fun build(names: List<SearchName>): List<IndexedName> = index(names) { it.lowercase() }

    override suspend fun buildFacets(facets: List<TitleFacet>): List<IndexedFacet> =
        indexFacets(facets) { it.lowercase() }
}

/** 按账号记下搜过的词，最近的在前。 */
class FakeSearchHistoryRepository : SearchHistoryRepository {
    val accounts = MutableStateFlow(emptyMap<String, List<String>>())

    override fun history(accountKey: String): Flow<List<String>> = accounts.map { it[accountKey].orEmpty() }

    override suspend fun record(accountKey: String, query: String) {
        accounts.value += accountKey to (listOf(query) + (accounts.value[accountKey].orEmpty() - query))
    }

    override suspend fun clear(accountKey: String) {
        accounts.value -= accountKey
    }
}
