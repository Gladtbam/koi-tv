package io.github.gladtbam.koi.feature.screensaver

import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.ScreensaverSettings
import io.github.gladtbam.koi.core.data.ServerAddresses
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeHomeLayoutRepository
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScreensaverSlidesTest {

    private val session = Session(
        server = ServerInfo(
            id = "s",
            name = "NAS",
            version = "10.11.0",
            type = ServerType.JELLYFIN,
            baseUrl = "http://nas:8096",
        ),
        userId = "u",
        userName = "koi",
        accessToken = "t",
    )

    private class Sessions(initial: Session?) : SessionRepository by unused() {
        override val activeSession = MutableStateFlow(initial)
    }

    private val addresses = object : ServerAddresses by unused() {
        override suspend fun prepare(key: String, recheck: Boolean) = Unit
    }

    private class Gate(var open: Boolean = true) : AccountGate by unused() {
        override suspend fun isOpen(key: String) = open
    }

    /** 每次取一批时按顺序给出 [batches] 里的下一项，给完后返回空列表。 */
    private class Library(vararg batches: ServerResult<List<MediaItem>>) : MediaLibraryService by unused() {
        private val pending = ArrayDeque(batches.toList())
        var calls = 0
        var libraries: ServerResult<List<MediaLibrary>> = ServerResult.Success(emptyList())

        override suspend fun libraries(session: Session) = libraries

        /** 限定了媒体库的，图的 id 是媒体库的 id。 */
        override suspend fun randomBackdrops(
            session: Session,
            limit: Int,
            libraryId: String?,
        ): ServerResult<List<MediaItem>> {
            calls++
            if (libraryId != null) return ServerResult.Success(listOf(item(libraryId)))
            return pending.removeFirstOrNull() ?: ServerResult.Success(emptyList())
        }
    }

    private val layouts = FakeHomeLayoutRepository()
    private val settings = FakePlaybackSettingsRepository()

    private fun TestScope.screensaver(sessions: SessionRepository, gate: AccountGate, library: MediaLibraryService) =
        ScreensaverSlides(sessions, gate, addresses, library, MediaLibraries(library, this, { 0 }), layouts, settings)

    private fun batch(vararg ids: String) = ServerResult.Success(ids.map { item(it) })

    private val allLoad: suspend (ItemImage) -> Boolean = { true }

    @Test
    fun `账号有 PIN 而还没输入时只显示时钟，输入后开始放图`() = runTest {
        val library = Library(batch("a"))
        val gate = Gate(open = false)
        val shown = mutableListOf<ScreensaverSlide>()
        val job = launch { screensaver(Sessions(session), gate, library).slides(allLoad).collect { shown += it } }
        runCurrent()
        assertNull(shown.single().item)
        assertEquals(0, library.calls)

        gate.open = true
        advanceTimeBy(ScreensaverSlides.RETRY_MILLIS + 1)
        assertEquals("a", shown.last().item?.id)
        job.cancel()
    }

    @Test
    fun `放到一半账号上了锁，下一页就只剩时钟`() = runTest {
        val gate = Gate()
        val slides = screensaver(Sessions(session), gate, Library(batch("a", "b", "c"), batch("d")))
        val shown = mutableListOf<ScreensaverSlide>()
        val job = launch { slides.slides(allLoad).collect { shown += it } }
        runCurrent()
        gate.open = false
        advanceTimeBy(SLIDE_MILLIS)
        runCurrent()
        assertEquals(listOf("a", null), shown.map { it.item?.id })
        job.cancel()
    }

    @Test
    fun `按一批里的顺序放，每张显示一阵`() = runTest {
        val library = Library(batch("a", "b", "c"))
        val slides = screensaver(Sessions(session), Gate(), library)
        val shown = mutableListOf<ScreensaverSlide>()
        val job = launch { slides.slides(allLoad).collect { shown += it } }

        runCurrent()
        assertEquals(listOf("a"), shown.map { it.item?.id })
        advanceTimeBy(SLIDE_MILLIS - 1)
        runCurrent()
        assertEquals(1, shown.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("a", "b"), shown.map { it.item?.id })
        assertEquals(listOf(0, 1), shown.map { it.index })
        job.cancel()
    }

    @Test
    fun `下载失败的图和没有背景图的条目跳过`() = runTest {
        val library =
            Library(ServerResult.Success(listOf(item("a"), item("b", backdrop = false), item("c"), item("d"))))
        val slides = screensaver(Sessions(session), Gate(), library)

        val shown = slides.slides { image -> "/c/" !in image.url }.take(2).toList()

        assertEquals(listOf("a", "d"), shown.map { it.item?.id })
    }

    @Test
    fun `一批放完再取一批，新一批的第一张正好是刚放过的就跳过`() = runTest {
        val library = Library(batch("a", "b"), batch("b", "c"))
        val slides = screensaver(Sessions(session), Gate(), library)

        val shown = slides.slides(allLoad).take(3).toList()

        assertEquals(listOf("a", "b", "c"), shown.map { it.item?.id })
        assertEquals(2, library.calls)
    }

    @Test
    fun `没登录时只显示时钟，登录后开始放图`() = runTest {
        val sessions = Sessions(null)
        val library = Library(batch("a"))
        val slides = screensaver(sessions, Gate(), library)
        val shown = mutableListOf<ScreensaverSlide>()
        val job = launch { slides.slides(allLoad).collect { shown += it } }

        runCurrent()
        assertEquals(1, shown.size)
        assertNull(shown[0].item)
        assertEquals(0, library.calls)

        sessions.activeSession.value = session
        advanceTimeBy(ScreensaverSlides.RETRY_MILLIS)
        runCurrent()
        assertEquals(listOf(null, "a"), shown.map { it.item?.id })
        job.cancel()
    }

    @Test
    fun `放过图以后取不到新的，继续显示上一张`() = runTest {
        val library = Library(batch("a"), ServerResult.Failure(ServerError.UNREACHABLE))
        val slides = screensaver(Sessions(session), Gate(), library)
        val shown = mutableListOf<ScreensaverSlide>()
        val job = launch { slides.slides(allLoad).collect { shown += it } }

        runCurrent()
        advanceTimeBy(SLIDE_MILLIS + ScreensaverSlides.RETRY_MILLIS * 2)
        runCurrent()

        assertEquals(listOf("a"), shown.map { it.item?.id })
        job.cancel()
    }

    @Test
    fun `图都下载不了时试几张就停，隔一阵再试`() = runTest {
        val library = Library(batch("a", "b", "c", "d", "e", "f", "g"))
        val slides = screensaver(Sessions(session), Gate(), library)
        var attempts = 0

        val first = slides.slides {
            attempts++
            false
        }.take(1).toList()

        assertNull(first.single().item)
        assertEquals(ScreensaverSlides.MAX_ATTEMPTS, attempts)
    }

    @Test
    fun `去掉的媒体库的图不放，其余的各取几张`() = runTest {
        val all =
            listOf(
                "anime" to LibraryType.TV_SHOWS,
                "movies" to LibraryType.MOVIES,
                "private" to LibraryType.MOVIES,
                "music" to LibraryType.MUSIC,
            )
        val library = Library(batch("private")).apply {
            libraries = ServerResult.Success(all.map { (id, type) -> MediaLibrary(id, id, type, image = null) })
        }
        layouts.update(session.key) { it.copy(screensaverExcluded = setOf("private")) }
        val shown = screensaver(Sessions(session), Gate(), library).slides(allLoad).take(2).toList()
        assertEquals(setOf("anime", "movies"), shown.map { it.item?.id }.toSet())
    }

    @Test
    fun `去掉了媒体库而读不到有哪些媒体库，或者全去掉了，只显示时钟`() = runTest {
        layouts.update(session.key) { it.copy(screensaverExcluded = setOf("private")) }
        val library = Library(batch("private")).apply { libraries = ServerResult.Failure(ServerError.UNREACHABLE) }
        assertNull(screensaver(Sessions(session), Gate(), library).slides(allLoad).first().item)
        library.libraries = ServerResult.Success(
            listOf(MediaLibrary("private", "private", LibraryType.MOVIES, image = null)),
        )
        assertNull(screensaver(Sessions(session), Gate(), library).slides(allLoad).first().item)
        assertEquals(0, library.calls)
    }

    @Test
    fun `按设置的间隔换图`() = runTest {
        settings.update { it.copy(screensaver = ScreensaverSettings(slideSeconds = 60)) }
        val slides = screensaver(Sessions(session), Gate(), Library(batch("a", "b")))
        val shown = mutableListOf<ScreensaverSlide>()
        val job = launch { slides.slides(allLoad).collect { shown += it } }
        advanceTimeBy(59_999)
        runCurrent()
        assertEquals(1, shown.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, shown.size)
        job.cancel()
    }
}

/** 默认的间隔。 */
private const val SLIDE_MILLIS = 20_000L

private fun item(id: String, backdrop: Boolean = true) = MediaItem(
    id = id,
    type = MediaType.MOVIE,
    name = id,
    backdrop = if (backdrop) ItemImage(url = "http://nas:8096/Items/$id/Images/Backdrop/0", blurHash = null) else null,
)
