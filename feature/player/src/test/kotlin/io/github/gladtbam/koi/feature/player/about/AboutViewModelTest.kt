package io.github.gladtbam.koi.feature.player.about

import io.github.gladtbam.koi.core.model.CastMember
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PartNumber
import io.github.gladtbam.koi.core.model.PersonKind
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.feature.player.FakeLibrary
import io.github.gladtbam.koi.feature.player.episode
import io.github.gladtbam.koi.feature.player.itemDetail
import io.github.gladtbam.koi.feature.player.movie
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AboutViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val library = FakeLibrary()
    private lateinit var viewModel: AboutViewModel

    @Before
    fun setUp() {
        viewModel = AboutViewModel(FakeSessionRepository(), library)
    }

    private fun member(id: String, vararg kinds: PersonKind, character: String? = null) =
        CastMember(id, id, kinds.toList(), character, image = null)
    private val series = MediaItem(id = "series", type = MediaType.SERIES, name = "series")

    private fun people() = (viewModel.uiState.value.people as Loadable.Loaded).value.map { it.personId }

    @Test
    fun `单集没写的主要演员从剧集上补，演员排在幕后人员前面`() {
        library.details["e1"] = ServerResult.Success(
            itemDetail(episode("e1")).copy(
                people = listOf(member("导演", PersonKind.DIRECTOR), member("客串", PersonKind.GUEST_STAR)),
            ),
        )
        library.details["series"] = ServerResult.Success(
            itemDetail(series).copy(
                people = listOf(
                    member("主演", PersonKind.ACTOR, character = "主角"),
                    member("导演", PersonKind.DIRECTOR),
                    member("编剧", PersonKind.WRITER),
                ),
            ),
        )
        viewModel.show(episode("e1"))
        assertEquals(listOf("客串", "主演", "导演", "编剧"), people())
    }

    @Test
    fun `一边读不到时列出另一边的，都读不到才算失败，再打开时重试`() {
        library.details["e1"] = ServerResult.Failure(ServerError.UNREACHABLE)
        library.details["series"] = ServerResult.Success(
            itemDetail(series).copy(people = listOf(member("主演", PersonKind.ACTOR))),
        )
        viewModel.show(episode("e1"))
        assertEquals(listOf("主演"), people())

        library.details["m1"] = ServerResult.Failure(ServerError.UNREACHABLE)
        viewModel.show(movie("m1"))
        assertEquals(Loadable.Failed, viewModel.uiState.value.people)
        library.details["m1"] = ServerResult.Success(itemDetail(movie("m1")))
        viewModel.show(movie("m1"))
        assertEquals(emptyList<String>(), people())
        // 读到了的不再读
        val requests = library.detailRequests.size
        viewModel.show(movie("m1"))
        assertEquals(requests, library.detailRequests.size)
    }

    @Test
    fun `分段影片读第一段的`() {
        library.details["film"] = ServerResult.Success(
            itemDetail(movie("film")).copy(people = listOf(member("主演", PersonKind.ACTOR))),
        )
        viewModel.show(movie("part2").copy(part = PartNumber("film", number = 2, count = 2)))
        assertEquals(listOf("主演"), people())
    }

    @Test
    fun `其他作品里没有正在播的这部剧和它的单集`() {
        library.details["e1"] = ServerResult.Success(itemDetail(episode("e1")))
        library.details["series"] = ServerResult.Success(itemDetail(series))
        library.personItems = {
            ServerResult.Success(listOf(movie("m1"), series, episode("e2"), episode("别的剧的").copy(seriesId = "other")))
        }
        viewModel.show(episode("e1"))
        viewModel.openPerson(member("主演", PersonKind.ACTOR))
        val works = viewModel.uiState.value.works as Loadable.Loaded
        assertEquals(listOf("m1", "别的剧的"), works.value.map { it.id })
    }

    @Test
    fun `一部剧只列一次`() {
        val other = series.copy(id = "other")
        val guest = listOf(episode("客串2").copy(seriesId = "third"), episode("客串1").copy(seriesId = "third"))
        val works = listOf(other, episode("other 的一集").copy(seriesId = "other"), movie("m1")) + guest
        assertEquals(listOf("other", "m1", "客串2"), otherWorks(works, movie("正在播")).map { it.id })
        assertEquals(works.map { it.id }.first(), otherWorks(works, playing = null).first().id)
    }

    @Test
    fun `换了一个人以后，前一个人晚到的作品不算`() {
        val slow = CompletableDeferred<ServerResult<List<MediaItem>>>()
        library.personItems = { if (it == "甲") slow.await() else ServerResult.Success(listOf(movie("乙的"))) }
        viewModel.openPerson(member("甲"))
        assertEquals(Loadable.Loading, viewModel.uiState.value.works)
        viewModel.openPerson(member("乙"))
        slow.complete(ServerResult.Success(listOf(movie("甲的"))))
        assertEquals(listOf("乙的"), (viewModel.uiState.value.works as Loadable.Loaded).value.map { it.id })
    }

    @Test
    fun `按一下展开作品的简介，再按收起，没读到时再按是重试`() {
        library.details["m1"] = ServerResult.Failure(ServerError.UNREACHABLE)
        viewModel.toggleWork(movie("m1"))
        assertEquals(OpenWork("m1", Loadable.Failed), viewModel.uiState.value.openWork)
        library.details["m1"] = ServerResult.Success(itemDetail(movie("m1")).copy(overview = " 简介 "))
        viewModel.toggleWork(movie("m1"))
        assertEquals(OpenWork("m1", Loadable.Loaded("简介")), viewModel.uiState.value.openWork)
        viewModel.toggleWork(movie("m1"))
        assertNull(viewModel.uiState.value.openWork)
    }
}
