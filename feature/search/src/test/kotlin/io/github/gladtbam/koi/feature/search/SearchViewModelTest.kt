package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.search.SearchInputServer
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.SearchName
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.testing.FakeLocalNetworkAccess
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.showing
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.feature.search.SearchViewModel.Companion.DEBOUNCE_MILLIS
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val sessions = FakeSessionRepository(testSession)
    private val service = FakeMediaLibraryService()
    private val playbackEvents = PlaybackEvents()

    private val history = FakeSearchHistoryRepository()
    private val others = FakeOtherAccounts()

    private fun viewModel(libraryId: String? = null, kind: BrowseKind = BrowseKind.ALL_TITLES) = SearchViewModel(
        libraryId,
        kind,
        sessions,
        service,
        DirectIndexBuilder(),
        history,
        others,
        SearchInputServer(File("unused")),
        playbackEvents,
        FakeLocalNetworkAccess(),
    ).also { showing(it.uiState) }

    private fun name(id: String, name: String, category: SearchCategory = SearchCategory.SERIES) =
        SearchName(id, name, category)

    /** 名称表里的条目在服务器上都取得到。 */
    private fun withNames(vararg entries: SearchName) {
        service.names = entries.toList()
        for (entry in entries) service.itemsById[entry.id] = item(entry.id)
    }

    private fun SearchViewModel.rows(): Map<SearchCategory, List<String>> =
        (uiState.value.content as SearchContent.Results).rows.associate { row ->
            row.category to row.items.map { it.id }
        }

    @Test
    fun `拼音找到的排在服务器结果前面，重复的只列一次`() = runTest {
        withNames(name("vinland", "Bing Hai Zhan Ji"), name("other", "Xin Shi Ji"))
        service.results["bhzj" to SearchCategory.SERIES] = listOf(item("server-1"), item("vinland"))
        val viewModel = viewModel()

        viewModel.submit("bhzj")
        runCurrent()

        assertEquals(mapOf(SearchCategory.SERIES to listOf("vinland", "server-1")), viewModel.rows())
        assertEquals(listOf(listOf("vinland")), service.idRequests)
    }

    @Test
    fun `按搜索键搜到东西才记进历史，边打字边搜的不记`() = runTest {
        service.results["冰海" to SearchCategory.SERIES] = listOf(item("a"))
        val viewModel = viewModel()

        viewModel.onQueryChange("冰海")
        advanceTimeBy(DEBOUNCE_MILLIS + 1)
        runCurrent()
        assertTrue(viewModel.uiState.value.content is SearchContent.Results)
        assertEquals(emptyList<String>(), viewModel.history.value)

        viewModel.submit("没有这部")
        runCurrent()
        assertEquals(emptyList<String>(), viewModel.history.value)

        viewModel.submit("冰海")
        runCurrent()
        assertEquals(listOf("冰海"), viewModel.history.value)
        viewModel.clearHistory()
        runCurrent()
        assertEquals(emptyList<String>(), viewModel.history.value)
    }

    @Test
    fun `没按搜索键但打开了结果，也记进历史`() = runTest {
        service.results["虫师" to SearchCategory.SERIES] = listOf(item("a"))
        val viewModel = viewModel()
        viewModel.onQueryChange("虫师")
        advanceTimeBy(DEBOUNCE_MILLIS + 1)
        runCurrent()

        viewModel.onResultOpened()
        runCurrent()
        assertEquals(listOf("虫师"), viewModel.history.value)
    }

    @Test
    fun `拼音的结果按分类放进各自的行`() = runTest {
        withNames(
            name("movie", "Bai Huo", SearchCategory.MOVIES),
            name("series", "Bai Hua Lu", SearchCategory.SERIES),
            name("box", "Bai He Ji", SearchCategory.COLLECTIONS),
        )
        val viewModel = viewModel()

        viewModel.submit("BH")
        runCurrent()

        assertEquals(
            mapOf(
                SearchCategory.MOVIES to listOf("movie"),
                SearchCategory.SERIES to listOf("series"),
                SearchCategory.COLLECTIONS to listOf("box"),
            ),
            viewModel.rows(),
        )
    }

    @Test
    fun `不像拼音的搜索词不读名称表`() = runTest {
        withNames(name("a", "Ba Ba"))
        val viewModel = viewModel()

        for (query in listOf("冰海", "b", "86", "b ", "bh-zj")) {
            viewModel.submit(query)
            runCurrent()
        }

        assertEquals(0, service.nameRequests)
    }

    @Test
    fun `名称表只读一次`() = runTest {
        withNames(name("vinland", "Bing Hai Zhan Ji"))
        val viewModel = viewModel()

        viewModel.submit("bh")
        runCurrent()
        viewModel.submit("bhz")
        runCurrent()

        assertEquals(1, service.nameRequests)
        assertEquals(mapOf(SearchCategory.SERIES to listOf("vinland")), viewModel.rows())
    }

    @Test
    fun `名称表读失败时只列服务器结果，下次搜索再读`() = runTest {
        withNames(name("vinland", "Bing Hai Zhan Ji"))
        service.namesFailure = ServerError.UNREACHABLE
        service.results["bhzj" to SearchCategory.MOVIES] = listOf(item("server-1"))
        val viewModel = viewModel()

        viewModel.submit("bhzj")
        runCurrent()
        assertEquals(mapOf(SearchCategory.MOVIES to listOf("server-1")), viewModel.rows())

        service.namesFailure = null
        viewModel.submit("bhzj")
        runCurrent()
        assertEquals(2, service.nameRequests)
        assertEquals(
            mapOf(SearchCategory.MOVIES to listOf("server-1"), SearchCategory.SERIES to listOf("vinland")),
            viewModel.rows(),
        )
    }

    @Test
    fun `拼音找到但服务器上已经没有的条目不列`() = runTest {
        withNames(name("gone", "Bing Hai"), name("here", "Bing Hu"))
        service.itemsById.remove("gone")
        val viewModel = viewModel()

        viewModel.submit("bh")
        runCurrent()

        assertEquals(mapOf(SearchCategory.SERIES to listOf("here")), viewModel.rows())
    }

    @Test
    fun `换了账号重新读名称表`() = runTest {
        withNames(name("vinland", "Bing Hai Zhan Ji"))
        val viewModel = viewModel()

        viewModel.submit("bh")
        runCurrent()
        sessions.setActive(testSession.copy(userId = "user-2"))
        viewModel.submit("bhz")
        runCurrent()

        assertEquals(2, service.nameRequests)
    }

    @Test
    fun `输入停下来后才搜，各分类同时查，只列有结果的分类`() = runTest {
        service.results["冰海" to SearchCategory.SERIES] = listOf(item("series", MediaType.SERIES))
        service.results["冰海" to SearchCategory.EPISODES] = listOf(
            item("ep1", MediaType.EPISODE),
            item("ep2", MediaType.EPISODE),
        )
        val viewModel = viewModel()

        viewModel.onQueryChange("  冰海 ")
        advanceTimeBy(DEBOUNCE_MILLIS - 1)
        runCurrent()
        assertTrue(service.requests.isEmpty())
        assertEquals(SearchContent.Idle, viewModel.uiState.value.content)

        advanceTimeBy(2)
        runCurrent()
        assertEquals(SearchCategory.entries.map { "冰海" to it }, service.requests)
        val state = viewModel.uiState.value
        assertEquals("冰海", state.query)
        val rows = (state.content as SearchContent.Results).rows
        assertEquals(listOf(SearchCategory.SERIES, SearchCategory.EPISODES), rows.map { it.category })
        assertEquals(listOf("ep1", "ep2"), rows[1].items.map { it.id })
    }

    @Test
    fun `连续输入只搜最后的文字`() = runTest {
        val viewModel = viewModel()

        viewModel.onQueryChange("冰")
        advanceTimeBy(DEBOUNCE_MILLIS / 2)
        viewModel.onQueryChange("冰海")
        advanceTimeBy(DEBOUNCE_MILLIS / 2)
        viewModel.onQueryChange("冰海战")
        advanceTimeBy(DEBOUNCE_MILLIS + 1)
        runCurrent()

        assertEquals(listOf("冰海战"), service.searchedQueries)
        assertEquals(SearchContent.NoResults, viewModel.uiState.value.content)
    }

    @Test
    fun `按搜索键马上搜，输入停下来后不再搜一次`() = runTest {
        val viewModel = viewModel()

        viewModel.onQueryChange("86")
        viewModel.submit("86")
        runCurrent()
        assertEquals(listOf("86"), service.searchedQueries)
        val requestCount = service.requests.size

        advanceTimeBy(DEBOUNCE_MILLIS + 1)
        runCurrent()
        assertEquals(requestCount, service.requests.size)
    }

    @Test
    fun `清空输入框回到开始的提示`() = runTest {
        service.results["86" to SearchCategory.SERIES] = listOf(item("86", MediaType.SERIES))
        val viewModel = viewModel()
        viewModel.submit("86")
        runCurrent()
        assertTrue(viewModel.uiState.value.content is SearchContent.Results)

        viewModel.onQueryChange("   ")
        runCurrent()

        assertEquals(SearchUiState(), viewModel.uiState.value)
    }

    @Test
    fun `一类失败只是不显示那一类，全都失败才显示错误，重试后重新搜`() = runTest {
        service.results["86" to SearchCategory.SERIES] = listOf(item("86", MediaType.SERIES))
        service.failures[SearchCategory.MOVIES] = ServerError.UNREACHABLE
        val viewModel = viewModel()

        viewModel.submit("86")
        runCurrent()
        val rows = (viewModel.uiState.value.content as SearchContent.Results).rows
        assertEquals(listOf(SearchCategory.SERIES), rows.map { it.category })

        SearchCategory.entries.forEach { service.failures[it] = ServerError.UNREACHABLE }
        viewModel.retry()
        runCurrent()
        assertEquals(SearchContent.Error(ServerError.UNREACHABLE), viewModel.uiState.value.content)

        service.failures.clear()
        viewModel.retry()
        runCurrent()
        assertTrue(viewModel.uiState.value.content is SearchContent.Results)
    }

    @Test
    fun `重新连上后自己重搜的，不把打了一半的词记进历史`() = runTest {
        SearchCategory.entries.forEach { service.failures[it] = ServerError.UNREACHABLE }
        val viewModel = viewModel()
        viewModel.onQueryChange("冰")
        advanceTimeBy(DEBOUNCE_MILLIS + 1)
        runCurrent()
        assertEquals(SearchContent.Error(ServerError.UNREACHABLE), viewModel.uiState.value.content)

        service.failures.clear()
        service.results["冰" to SearchCategory.SERIES] = listOf(item("a"))
        viewModel.retry(byUser = false)
        runCurrent()
        assertTrue(viewModel.uiState.value.content is SearchContent.Results)
        assertEquals(emptyList<String>(), viewModel.history.value)
    }

    @Test
    fun `看完或标记了某一项后在后台重新搜，出错时保留原来的结果`() = runTest {
        service.results["86" to SearchCategory.SERIES] = listOf(item("86", MediaType.SERIES))
        val viewModel = viewModel()
        viewModel.submit("86")
        runCurrent()
        val before = service.requests.size

        playbackEvents.onUserDataChanged("86")
        runCurrent()
        assertEquals(before + SearchCategory.entries.size, service.requests.size)
        assertTrue(viewModel.uiState.value.content is SearchContent.Results)

        SearchCategory.entries.forEach { service.failures[it] = ServerError.UNREACHABLE }
        playbackEvents.onUserDataChanged("86")
        runCurrent()
        assertEquals(mapOf(SearchCategory.SERIES to listOf("86")), viewModel.rows())

        // 从服务器上删掉了
        service.failures.clear()
        service.results.clear()
        playbackEvents.onUserDataChanged("86")
        runCurrent()
        assertEquals(SearchContent.NoResults, viewModel.uiState.value.content)
    }

    @Test
    fun `令牌失效时退出登录`() = runTest {
        service.failures[SearchCategory.EPISODES] = ServerError.SESSION_EXPIRED
        val viewModel = viewModel()

        viewModel.submit("86")
        runCurrent()

        assertNull(sessions.active)
    }

    // ---- 演职人员 ----

    private val actor = Person("p1", "某演员", image = null)

    @Test
    fun `名字匹配的演职人员和其他结果一起列出，只有人物时也算搜到了`() = runTest {
        service.people["某"] = listOf(actor)
        val viewModel = viewModel()

        viewModel.submit("某")
        runCurrent()
        assertEquals(SearchContent.Results(emptyList(), listOf(actor)), viewModel.uiState.value.content)
        assertEquals(listOf("某"), viewModel.history.value)

        service.results["某" to SearchCategory.SERIES] = listOf(item("a"))
        viewModel.retry()
        runCurrent()
        assertEquals(
            SearchContent.Results(listOf(SearchRow(SearchCategory.SERIES, listOf(item("a")))), listOf(actor)),
            viewModel.uiState.value.content,
        )
    }

    @Test
    fun `搜人物出错时只是没有这一行，也不退出登录`() = runTest {
        service.results["某" to SearchCategory.SERIES] = listOf(item("a"))
        service.peopleFailure = ServerError.SESSION_EXPIRED
        val viewModel = viewModel()

        viewModel.submit("某")
        runCurrent()

        assertEquals(mapOf(SearchCategory.SERIES to listOf("a")), viewModel.rows())
        assertNotNull(sessions.active)
    }

    @Test
    fun `人物只在当前账号上搜，标记了某一项后保留原来的，不重新搜`() = runTest {
        others.sessions = listOf(emby)
        service.people["某"] = listOf(actor)
        service.results["某" to SearchCategory.SERIES] = listOf(item("a"))
        service.resultsBySession[emby.key] = mapOf(("某" to SearchCategory.MOVIES) to listOf(item("b")))
        val viewModel = viewModel()
        viewModel.submit("某")
        runCurrent()
        assertEquals(1, viewModel.uiState.value.others.size)

        service.results["某" to SearchCategory.SERIES] = listOf(item("a").copy(name = "新的名字"))
        playbackEvents.onUserDataChanged("a")
        runCurrent()

        val content = viewModel.uiState.value.content as SearchContent.Results
        assertEquals("新的名字", content.rows.single().items.single().name)
        assertEquals(listOf(actor), content.people)
        assertEquals(listOf(testSession.key to "某"), service.peopleRequests)
    }

    // ---- 其他服务器 ----

    private val emby = testSession.copy(
        server = testSession.server.copy(id = "server-2", name = "另一台", type = ServerType.EMBY),
        accessToken = "token-2",
    )

    @Test
    fun `其他服务器的结果排在后面，注明是哪台的`() = runTest {
        others.sessions = listOf(emby)
        service.results["虫师" to SearchCategory.SERIES] = listOf(item("a"))
        service.resultsBySession[emby.key] = mapOf(("虫师" to SearchCategory.MOVIES) to listOf(item("b")))
        val viewModel = viewModel()

        viewModel.submit("虫师")
        runCurrent()

        assertEquals(mapOf(SearchCategory.SERIES to listOf("a")), viewModel.rows())
        assertEquals(
            listOf(OtherServerResults(emby.key, "另一台", listOf(SearchRow(SearchCategory.MOVIES, listOf(item("b")))))),
            viewModel.uiState.value.others,
        )
    }

    @Test
    fun `只有别的服务器上有时，也记进历史`() = runTest {
        others.sessions = listOf(emby)
        service.resultsBySession[emby.key] = mapOf(("虫师" to SearchCategory.MOVIES) to listOf(item("b")))
        val viewModel = viewModel()

        viewModel.submit("虫师")
        runCurrent()

        assertEquals(SearchContent.NoResults, viewModel.uiState.value.content)
        assertEquals(1, viewModel.uiState.value.others.size)
        assertEquals(listOf("虫师"), viewModel.history.value)
    }

    @Test
    fun `别的服务器上搜到了，就不再等这个账号的名单`() = runTest {
        others.sessions = listOf(emby)
        service.resultsBySession[emby.key] = mapOf(("虫师" to SearchCategory.MOVIES) to listOf(item("b")))
        service.facetsAfterMillis = 10_000
        val viewModel = viewModel()

        viewModel.submit("虫师")
        advanceTimeBy(4_400)
        runCurrent()
        assertEquals(SearchContent.Loading, viewModel.uiState.value.content)
        advanceTimeBy(200)
        runCurrent()

        assertEquals(SearchContent.NoResults, viewModel.uiState.value.content)
        assertEquals(1, viewModel.uiState.value.others.size)
    }

    @Test
    fun `别的服务器上先搜到了，这个账号的人物慢一些也会列出来`() = runTest {
        others.sessions = listOf(emby)
        service.resultsBySession[emby.key] = mapOf(("某人" to SearchCategory.MOVIES) to listOf(item("b")))
        service.people["某人"] = listOf(Person("p1", "某人", image = null))
        service.peopleAfterMillis = 3_000
        val viewModel = viewModel()

        viewModel.submit("某人")
        advanceTimeBy(3_100)
        runCurrent()

        assertEquals("某人", (viewModel.uiState.value.content as SearchContent.Results).people.single().name)
        assertEquals(1, viewModel.uiState.value.others.size)
    }

    @Test
    fun `别的服务器还没搜完时标记了某一项，不打断它，照样记进历史`() = runTest {
        others.sessions = listOf(emby)
        others.readyAfterMillis = 3_000
        service.results["虫师" to SearchCategory.SERIES] = listOf(item("a"))
        service.resultsBySession[emby.key] = mapOf(("虫师" to SearchCategory.MOVIES) to listOf(item("b")))
        val viewModel = viewModel()
        viewModel.submit("虫师")
        runCurrent()

        playbackEvents.onUserDataChanged("a")
        runCurrent()
        assertEquals(emptyList<OtherServerResults>(), viewModel.uiState.value.others)

        advanceTimeBy(3_001)
        runCurrent()
        assertEquals(1, viewModel.uiState.value.others.size)
        assertEquals(listOf("虫师"), viewModel.history.value)
    }

    @Test
    fun `别的服务器出错或令牌失效时不影响当前账号`() = runTest {
        others.sessions = listOf(emby)
        service.results["虫师" to SearchCategory.SERIES] = listOf(item("a"))
        service.failuresBySession[emby.key] = ServerError.SESSION_EXPIRED
        val viewModel = viewModel()

        viewModel.submit("虫师")
        runCurrent()

        assertEquals(mapOf(SearchCategory.SERIES to listOf("a")), viewModel.rows())
        assertEquals(emptyList<OtherServerResults>(), viewModel.uiState.value.others)
        assertNotNull(sessions.active)
    }

    @Test
    fun `换了搜索词后不再显示上一个词在别的服务器上的结果`() = runTest {
        others.sessions = listOf(emby)
        service.resultsBySession[emby.key] = mapOf(("虫师" to SearchCategory.MOVIES) to listOf(item("b")))
        val viewModel = viewModel()
        viewModel.submit("虫师")
        runCurrent()

        viewModel.submit("没有这部")
        runCurrent()
        assertEquals(emptyList<OtherServerResults>(), viewModel.uiState.value.others)
    }

    @Test
    fun `全拼不用打完也找得到`() = runTest {
        withNames(name("vinland", "Bing Hai Zhan Ji"), name("other", "Xin Shi Ji"))
        val viewModel = viewModel()
        viewModel.submit("bing ha")
        runCurrent()
        assertEquals(mapOf(SearchCategory.SERIES to listOf("vinland")), viewModel.rows())
    }

    @Test
    fun `只在一个媒体库里搜时，不搜别的服务器和人物`() = runTest {
        withNames(name("vinland", "Bing Hai Zhan Ji"))
        others.sessions = listOf(emby)
        service.resultsBySession[emby.key] = mapOf(("bhzj" to SearchCategory.SERIES) to listOf(item("x")))
        service.people["bhzj"] = listOf(Person("p", "某人", image = null))
        val viewModel = viewModel(libraryId = "lib")
        viewModel.submit("bhzj")
        runCurrent()

        assertEquals(mapOf(SearchCategory.SERIES to listOf("vinland")), viewModel.rows())
        assertEquals(emptyList<OtherServerResults>(), viewModel.uiState.value.others)
        assertEquals(emptyList<Pair<String, String>>(), service.peopleRequests)
        assertEquals(setOf<String?>("lib"), service.libraries)
    }

    private val suspense = TitleFacet(TitleFacet.Kind.GENRE, "7", "Suspense")

    private fun SearchViewModel.facets() = (uiState.value.content as SearchContent.Results).facets.map { it.name }

    private fun asked(libraryId: String?, kind: BrowseKind) =
        TitleFacet.Kind.entries.map { Triple(it, libraryId, kind) }

    @Test
    fun `名字里有这个词的类型、制作公司和标签单独列出，名单打开页面时读一次`() = runTest {
        service.facets = listOf(
            suspense,
            TitleFacet(TitleFacet.Kind.STUDIO, "9", "Studio Bones"),
            TitleFacet(TitleFacet.Kind.TAG, "suspense", "suspense"),
        )
        val viewModel = viewModel()
        assertEquals(asked(null, BrowseKind.ALL_TITLES), service.facetRequests)

        viewModel.submit("sus")
        runCurrent()
        assertEquals("没有片名对得上也算搜到了；和类型重名的标签不列", listOf("Suspense"), viewModel.facets())
        assertEquals(listOf("sus"), viewModel.history.value)

        viewModel.submit("bones")
        runCurrent()
        assertEquals(listOf("Studio Bones"), viewModel.facets())
        assertEquals(3, service.facetRequests.size)
    }

    @Test
    fun `名单没读到或者太慢时照常显示别的，读到以后再搜就有`() = runTest {
        service.facets = null
        service.results["Suspense" to SearchCategory.MOVIES] = listOf(item("a"))
        val viewModel = viewModel()
        viewModel.submit("Suspense")
        runCurrent()
        assertEquals(emptyList<String>(), viewModel.facets())
        service.facetRequests.clear()

        // 服务器刚刚没有回应，一分钟里不再读，没搜到时也不用等
        viewModel.submit("nothing")
        runCurrent()
        assertEquals(emptyList<Any>(), service.facetRequests)
        advanceTimeBy(60_001)

        service.facets = listOf(suspense, TitleFacet(TitleFacet.Kind.TAG, "Suspenseful", "Suspenseful"))
        service.facetsAfterMillis = 1_000
        viewModel.submit("Suspense")
        advanceTimeBy(1_600)
        runCurrent()
        assertEquals("读完的先用上，没读完的不等", listOf("Suspense"), viewModel.facets())
        assertEquals("一份一份地读", 2, service.facetRequests.size)
        advanceTimeBy(1_000)
        viewModel.submit("Suspense")
        advanceTimeBy(1_100)
        runCurrent()
        assertEquals(listOf("Suspense", "Suspenseful"), viewModel.facets())
        assertEquals("读过的不再读", asked(null, BrowseKind.ALL_TITLES), service.facetRequests)
    }

    @Test
    fun `打开搜索页时还没连上网，连上以后再搜或者重试，名单就重新读`() = runTest {
        service.facets = null
        service.facetsFailure = ServerError.HOST_NOT_FOUND
        val viewModel = viewModel()
        runCurrent()
        service.facets = listOf(suspense)
        viewModel.submit("Suspense")
        runCurrent()
        assertEquals(listOf("Suspense"), viewModel.facets())

        service.facets = null
        service.facetsFailure = ServerError.NO_RESPONSE
        val waiting = viewModel()
        runCurrent()
        service.facets = listOf(suspense)
        waiting.onQueryChange("Suspense")
        waiting.retry()
        runCurrent()
        assertEquals("等不到回应的，重试时也重新读", listOf("Suspense"), waiting.facets())
    }

    @Test
    fun `人物搜得慢时，别的都没搜到就等它，不先说没有`() = runTest {
        service.people["某人"] = listOf(Person("p1", "某人", image = null))
        service.peopleAfterMillis = 4_000
        val viewModel = viewModel()
        viewModel.submit("某人")
        advanceTimeBy(3_900)
        runCurrent()
        assertEquals(SearchContent.Loading, viewModel.uiState.value.content)
        advanceTimeBy(200)
        runCurrent()
        assertEquals("某人", (viewModel.uiState.value.content as SearchContent.Results).people.single().name)
    }

    @Test
    fun `会话补上了权限时名单不用重新读，重新登录过才重新读`() = runTest {
        service.facets = listOf(suspense)
        val viewModel = viewModel()
        suspend fun searchAs(session: Session) {
            sessions.setActive(session)
            viewModel.submit("sus")
            runCurrent()
            assertEquals(listOf("Suspense"), viewModel.facets())
        }
        searchAs(testSession.copy(administrator = true))
        assertEquals(3, service.facetRequests.size)
        searchAs(testSession.copy(accessToken = "new"))
        assertEquals(6, service.facetRequests.size)
    }

    @Test
    fun `别的都没搜到时等名单读完，不先说没有`() = runTest {
        service.facets = listOf(suspense)
        service.facetsAfterMillis = 3_000
        val viewModel = viewModel()
        viewModel.submit("sus")
        advanceTimeBy(2_500)
        runCurrent()
        assertEquals(SearchContent.Loading, viewModel.uiState.value.content)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals("读完的那份里就有，不等剩下的两份", listOf("Suspense"), viewModel.facets())
        advanceTimeBy(6_000)

        // 名单里也没有；名单一直读不完时也不能一直等
        viewModel.submit("nothing")
        runCurrent()
        assertEquals(SearchContent.NoResults, viewModel.uiState.value.content)
        service.facetsAfterMillis = 10 * 60_000
        val stuck = viewModel()
        stuck.submit("sus")
        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(SearchContent.Loading, stuck.uiState.value.content)
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(SearchContent.NoResults, stuck.uiState.value.content)
    }

    @Test
    fun `只搜一个媒体库时只找这个库里的，不是电影和剧集的库没有`() = runTest {
        service.facets = listOf(suspense)
        val shows = viewModel("lib", BrowseKind.TV_SHOWS)
        shows.submit("Suspense")
        runCurrent()
        assertEquals(listOf("Suspense"), shows.facets())

        val videos = viewModel("home", BrowseKind.FOLDER)
        videos.submit("Suspense")
        runCurrent()
        assertEquals(SearchContent.NoResults, videos.uiState.value.content)
        assertEquals(asked("lib", BrowseKind.TV_SHOWS), service.facetRequests)
    }
}
