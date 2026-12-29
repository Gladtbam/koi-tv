package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.AddedItem
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeLibraryVisitRepository
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NewItemsTest {

    private val library = mutableListOf<AddedItem>()
    private var failing = false
    private var now = Instant.parse("2026-12-01T20:00:00Z")
    private val visits = FakeLibraryVisitRepository()
    private val newItems = NewItems(
        object : MediaLibraryService by unused() {
            override suspend fun recentlyAdded(session: Session, limit: Int): ServerResult<List<AddedItem>> =
                if (failing) {
                    ServerResult.Failure(ServerError.UNREACHABLE)
                } else {
                    ServerResult.Success(library.sortedByDescending { it.addedAt }.take(limit))
                }
        },
        visits,
        { now.toEpochMilli() },
    )

    private fun add(
        id: String,
        series: String? = null,
        season: String? = null,
        position: Long? = null,
        at: Instant = now,
    ) {
        val type = if (series == null) MediaType.MOVIE else MediaType.EPISODE
        library += AddedItem(
            MediaItem(id, type, id, seriesId = series, seasonId = season, resumePositionMillis = position),
            at,
        )
    }

    private fun pass(time: Duration) {
        now = now.plusMillis(time.inWholeMilliseconds)
    }

    /** 过了 [time] 再打开 Koi。 */
    private suspend fun openAfter(time: Duration): Set<String>? {
        pass(time)
        return newItems.get(testSession)
    }

    @Test
    fun `第一次打开时一个都不标，之后入库的才标，剧和季也标`() = runTest {
        add("old")
        assertEquals(emptySet<String>(), openAfter(1.hours))
        pass(1.hours)
        add("film")
        add("e2", series = "show", season = "s1")
        assertEquals(setOf("film", "e2", "show", "s1"), openAfter(1.hours))
    }

    @Test
    fun `看到以后标三天，天天打开也一样`() = runTest {
        add("old")
        openAfter(1.hours)
        pass(1.days)
        add("film")
        repeat(3) { assertEquals(setOf("film"), openAfter(1.days)) }
        assertEquals(emptySet<String>(), openAfter(1.days))
    }

    @Test
    fun `很久没打开，再打开时这段时间入库的都标`() = runTest {
        add("old")
        openAfter(1.hours)
        pass(2.days)
        add("film")
        pass(20.days)
        add("later")
        assertEquals(setOf("film", "later"), openAfter(1.hours))
        assertEquals(emptySet<String>(), openAfter(3.days))
    }

    @Test
    fun `开始看了就不标，最新的看完了也不会把旧的标成新的`() = runTest {
        add("old")
        pass(1.hours)
        add("newest")
        openAfter(1.hours)
        library.removeAll { it.item.id == "newest" }
        for (day in 1..5) assertEquals(emptySet<String>(), openAfter(1.days))
        add("started", position = 60_000)
        assertEquals(emptySet<String>(), openAfter(1.hours))
    }

    @Test
    fun `文件时间写错、在很久以后的不算，不影响之后入库的`() = runTest {
        add("old")
        add("wrong", at = Instant.parse("2040-01-01T00:00:00Z"))
        assertEquals(emptySet<String>(), openAfter(1.hours))
        pass(1.hours)
        add("film")
        assertEquals(setOf("film"), openAfter(1.hours))
    }

    @Test
    fun `电视刚开机、时钟还没走对时不标，也不记`() = runTest {
        add("old")
        openAfter(1.hours)
        add("film", at = now.plusSeconds(3600))
        val real = now
        now = Instant.EPOCH
        assertEquals(emptySet<String>(), newItems.get(testSession))
        now = real
        assertEquals(setOf("film"), openAfter(2.hours))
    }

    @Test
    fun `盒子断电后从出厂日期走起时，不清掉以前记的`() = runTest {
        add("ancient", at = now - 900.days)
        add("old")
        openAfter(1.hours)
        val right = now
        now = right - 700.days
        assertEquals(emptySet<String>(), newItems.get(testSession))
        now = right
        assertEquals(emptySet<String>(), openAfter(1.hours))
        add("film")
        assertEquals(setOf("film"), openAfter(1.hours))
    }

    private operator fun Instant.minus(time: Duration): Instant = minusMillis(time.inWholeMilliseconds)

    @Test
    fun `没读到时不知道有没有新的`() = runTest {
        failing = true
        assertNull(newItems.get(testSession))
        assertEquals(emptyMap<String, List<LibraryVisit>>(), visits.accounts)
    }
}
