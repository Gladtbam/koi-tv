package io.github.gladtbam.koi.core.data.fonts

import io.github.gladtbam.koi.core.data.FakeAddresses
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.AccountInfo
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.RemoteFile
import io.github.gladtbam.koi.core.model.RemoteFont
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TranscodeRequest
import io.github.gladtbam.koi.core.model.TrickplayInfo
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FallbackFontsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val session = Session(
        server = ServerInfo("srv1", "NAS", "10.11.0", ServerType.JELLYFIN, "https://nas"),
        userId = "u1",
        userName = "koi",
        accessToken = "token",
    )

    private class FakeService : PlaybackService {
        var fonts: ServerResult<List<RemoteFont>> = ServerResult.Success(emptyList())
        override suspend fun fallbackFonts(session: Session) = fonts
        override fun fallbackFontFile(session: Session, name: String) =
            RemoteFile("https://nas/f/$name", mapOf("Authorization" to "t"))
        override fun bitrateTestFile(session: Session, sizeBytes: Int): RemoteFile = error("没用到")
        override fun directPlaySource(session: Session, itemId: String, version: MediaVersion): PlaybackSource =
            error("没用到")
        override suspend fun transcodeSource(
            session: Session,
            itemId: String,
            version: MediaVersion,
            request: TranscodeRequest,
        ) = error("没用到")
        override suspend fun account(session: Session): ServerResult<AccountInfo> = error("没用到")
        override suspend fun stopTranscode(session: Session, playSessionId: String): ServerResult<Unit> = error("没用到")
        override suspend fun reportStart(session: Session, report: PlaybackReport): ServerResult<Unit> = error("没用到")
        override suspend fun lastPlayed(session: Session, itemId: String): ServerResult<Instant?> = error("没用到")
        override suspend fun uploadDiagnostics(session: Session, report: String): ServerResult<String> = error("没用到")
        override suspend fun mediaSegments(session: Session, itemId: String): ServerResult<List<MediaSegment>> =
            error("没用到")
        override suspend fun trickplay(session: Session, itemId: String): ServerResult<List<TrickplayInfo>> =
            error("没用到")
        override suspend fun trickplayTile(
            session: Session,
            itemId: String,
            mediaSourceId: String,
            width: Int,
            index: Int,
        ) = error("没用到")
        override suspend fun searchRemoteSubtitles(
            session: Session,
            itemId: String,
            version: MediaVersion,
            language: String,
        ): ServerResult<List<RemoteSubtitle>> = error("没用到")
        override suspend fun downloadRemoteSubtitle(
            session: Session,
            itemId: String,
            version: MediaVersion,
            subtitleId: String,
        ): ServerResult<Int?> = error("没用到")
        override suspend fun reportProgress(session: Session, report: PlaybackReport): ServerResult<Unit> = error("没用到")
        override suspend fun reportStopped(session: Session, report: PlaybackReport): ServerResult<Unit> = error("没用到")
    }

    private object NoSessions : SessionRepository {
        override val activeSession: Flow<Session?> = flowOf(null)
        override val sessions: Flow<List<Session>> = flowOf(emptyList())
        override suspend fun setActive(session: Session) = Unit
        override suspend fun switchTo(key: String) = Unit
        override suspend fun expire(session: Session) = Unit
        override suspend fun update(key: String, transform: (Session) -> Session) = Unit
        override suspend fun move(key: String, offset: Int) = Unit

        override suspend fun remove(key: String, next: String?) = Unit
    }

    private val service = FakeService()

    /** 服务器上的文件：文件名到内容；下载时记下下载了哪些。 */
    private val serverFiles = mutableMapOf<String, ByteArray>()
    private val downloaded = mutableListOf<String>()
    private var failDownloads = false
    private var freeBytes = Long.MAX_VALUE

    private val root by lazy { File(folder.root, "fallback-fonts") }
    private val fonts by lazy {
        FallbackFonts(
            root,
            service,
            NoSessions,
            ReadySession(emptyFlow(), emptyFlow(), FakeAddresses()) { 0L },
            { file, target ->
                val name = file.url.substringAfterLast('/')
                if (failDownloads) throw IOException("断网")
                downloaded += name
                target.writeBytes(serverFiles.getValue(name))
            },
            { 1_000L },
            { freeBytes },
        )
    }

    private fun publish(vararg files: Pair<String, ByteArray>, modified: Long = 1L) {
        serverFiles.clear()
        serverFiles.putAll(files)
        service.fonts = ServerResult.Success(
            files.map { (name, bytes) -> RemoteFont(name, bytes.size.toLong(), modified) },
        )
    }

    private val dir get() = File(root, "srv1")

    @Test
    fun `清除后没有字体，下次同步重新下载`() = runTest {
        publish("a.ttf" to testFont("A"))
        fonts.sync(session)
        fonts.clear()
        assertEquals(0, root.list()!!.size)
        assertEquals(FallbackFontStatus(), fonts.status.value.getValue("srv1"))

        downloaded.clear()
        fonts.sync(session)
        assertEquals(listOf("a.ttf"), downloaded)
    }

    @Test
    fun `只下载新增和改过的，服务器上删掉的也删掉`() = runTest {
        publish("a.ttf" to testFont("A"), "b.otf" to testFont("B"))
        fonts.sync(session)
        assertEquals(listOf("a.ttf", "b.otf"), downloaded)
        assertEquals(setOf("a.ttf", "b.otf"), dir.list()!!.toSet())
        val status = fonts.status.value.getValue("srv1")
        assertEquals(listOf("A", "B"), status.fonts.map { it.faces.first().family })
        assertEquals(1_000L, status.lastSyncMillis)
        assertFalse(status.syncing)

        downloaded.clear()
        publish("a.ttf" to testFont("A"), "c.ttf" to testFont("C"))
        fonts.sync(session)
        assertEquals(listOf("c.ttf"), downloaded)
        assertEquals(setOf("a.ttf", "c.ttf"), dir.list()!!.toSet())

        // 服务器上改过（修改时间变了）的重新下载
        downloaded.clear()
        publish("a.ttf" to testFont("A2"), "c.ttf" to testFont("C"), modified = 2L)
        fonts.sync(session)
        assertEquals(listOf("a.ttf", "c.ttf"), downloaded)
    }

    @Test
    fun `连不上或下载失败时保留已经同步的字体`() = runTest {
        publish("a.ttf" to testFont("A"))
        fonts.sync(session)
        service.fonts = ServerResult.Failure(ServerError.UNREACHABLE)
        fonts.sync(session)
        var status = fonts.status.value.getValue("srv1")
        assertEquals(ServerError.UNREACHABLE, status.error)
        assertEquals(listOf("A"), status.fonts.map { it.faces.first().family })

        publish("a.ttf" to testFont("A-new"), modified = 5L)
        failDownloads = true
        fonts.sync(session)
        status = fonts.status.value.getValue("srv1")
        assertEquals(1, status.failedDownloads)
        assertEquals(listOf("A"), status.fonts.map { it.faces.first().family })
    }

    @Test
    fun `下载到的不是字体时不放进去`() = runTest {
        publish("a.ttf" to "<html>error</html>".toByteArray())
        fonts.sync(session)
        assertTrue(dir.list()!!.isEmpty())
        assertEquals(1, fonts.status.value.getValue("srv1").failedDownloads)
    }

    @Test
    fun `Emby 没有后备字体`() = runTest {
        service.fonts = ServerResult.Failure(ServerError.NOT_SUPPORTED)
        fonts.sync(session)
        val status = fonts.status.value.getValue("srv1")
        assertEquals(ServerError.NOT_SUPPORTED, status.error)
        assertNull(status.lastSyncMillis)
    }

    @Test
    fun `存储空间不够时不下载，留着原来的，空间够了再补上`() = runTest {
        publish("a.ttf" to testFont("A"))
        fonts.sync(session)
        downloaded.clear()
        publish("a.ttf" to testFont("A2"), "b.ttf" to testFont("B"), modified = 2L)
        freeBytes = ImportedFonts.RESERVED_SPACE_BYTES
        fonts.sync(session)
        val status = fonts.status.value.getValue("srv1")
        assertEquals(emptyList<String>(), downloaded)
        assertEquals(2 to 0, status.skippedForSpace to status.failedDownloads)
        assertEquals(listOf("A"), status.fonts.map { it.faces.first().family })

        freeBytes = Long.MAX_VALUE
        fonts.sync(session)
        assertEquals(listOf("A2", "B"), fonts.status.value.getValue("srv1").fonts.map { it.faces.first().family })
        assertEquals(0, fonts.status.value.getValue("srv1").skippedForSpace)
    }

    @Test
    fun `重新打开应用时读出上次的同步记录`() = runTest {
        publish("a.ttf" to testFont("A"))
        fonts.sync(session)
        val reopened =
            FallbackFonts(
                root,
                service,
                NoSessions,
                ReadySession(emptyFlow(), emptyFlow(), FakeAddresses()) { 0L },
                { _, _ -> error("不该下载") },
                { 0L },
                { Long.MAX_VALUE },
            )
        reopened.load("srv1")
        assertEquals(listOf("A"), reopened.status.value.getValue("srv1").fonts.map { it.faces.first().family })
        assertEquals(1_000L, reopened.status.value.getValue("srv1").lastSyncMillis)
    }

    @Test
    fun `按服务器的顺序挑，合计不超过上限，格式不支持的跳过`() {
        val plan = planFallbackSync(
            listOf(
                RemoteFont("big.ttf", 60, null),
                RemoteFont("web.woff2", 1, null),
                RemoteFont("too-big.ttf", 50, null),
                RemoteFont("small.otf", 30, null),
                RemoteFont("BIG.ttf", 1, null),
                RemoteFont("set.TTC", 10, null),
            ),
            capBytes = 100,
        )
        assertEquals(listOf("big.ttf", "small.otf", "set.TTC"), plan.wanted.map { it.name })
        assertEquals(listOf("too-big.ttf"), plan.skippedForSize.map { it.name })
        assertEquals(listOf("web.woff2"), plan.unsupported.map { it.name })
    }
}
