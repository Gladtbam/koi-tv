package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.RemoteFile
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StreamQuality
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPrefetchTest {

    private val server = ServerInfo("server-1", "家里的服务器", "10.11.0", ServerType.JELLYFIN, "http://192.168.1.10:8096")
    private val koi = Session(server, userId = "user-1", userName = "koi", accessToken = "token-1")
    private val xiaohong = Session(server, userId = "user-2", userName = "小红", accessToken = "token-2")

    private val version = MediaVersion(
        id = "v1", name = "1080p", container = "mkv", sizeBytes = null, bitrate = 20_000_000, video = null,
        audioTracks = emptyList(), subtitleTracks = emptyList(), defaultAudioIndex = null, defaultSubtitleIndex = null,
    )
    private val movie = detail(MediaItem(id = "movie", type = MediaType.MOVIE, name = "电影"), listOf(version))
    private val series = detail(MediaItem(id = "series", type = MediaType.SERIES, name = "剧集"), emptyList())

    private fun detail(item: MediaItem, versions: List<MediaVersion>) = ItemDetail(
        item = item, originalTitle = null, overview = null, genres = emptyList(), officialRating = null,
        communityRating = null, endYear = null, continuing = false, backdrop = null, versions = versions,
    )

    private val settings = MutableStateFlow(PlaybackSettings())
    private val downloads = mutableListOf<String>()
    private var clock = 0L

    /** 每次下载都算 0.6 秒收到 512 KB。 */
    private val estimator = BandwidthEstimator(
        playbackService = bitrateTestOnly(),
        probe = object : BandwidthProbe {
            override suspend fun download(file: RemoteFile, deadlineMillis: Long): List<ProbeProgress> {
                downloads += file.url
                return listOf(ProbeProgress(nanos = 300_000_000L, bytes = 256 * 1024L), ProbeProgress(nanos = 600_000_000L, bytes = 512 * 1024L))
            }

            override suspend fun roundTrips(file: RemoteFile, count: Int): List<Long> = error("没用到")
        },
        now = { clock },
        log = {},
    )

    private fun prefetch(scope: CoroutineScope) = DefaultPlaybackPrefetch(estimator, settingsOf(settings), scope) { clock }

    private fun TestScope.measuredAfterShowing(session: Session, detail: ItemDetail): Boolean {
        prefetch(this).itemShown(session, detail)
        advanceUntilIdle()
        return downloads.isNotEmpty()
    }

    @Test
    fun `详情页显示一会儿后在后台量网速`() = runTest {
        prefetch(this).itemShown(koi, movie)
        advanceTimeBy(DefaultPlaybackPrefetch.MEASURE_DELAY_MS - 1)
        runCurrent()
        assertTrue(downloads.isEmpty())

        advanceUntilIdle()
        assertEquals(1, downloads.size)
    }

    @Test
    fun `剧集页也先量，连着打开几个详情页只量一次`() = runTest {
        val prefetch = prefetch(this)
        prefetch.itemShown(koi, series)
        prefetch.itemShown(koi, movie)
        advanceUntilIdle()
        prefetch.itemShown(koi, movie)
        advanceUntilIdle()
        assertEquals(1, downloads.size)
    }

    @Test
    fun `设置关着时不量`() = runTest {
        settings.value = PlaybackSettings(lowerQualityOnSlowNetwork = false)
        assertEquals(false, measuredAfterShowing(koi, movie))
    }

    @Test
    fun `默认画质不是原画时不量`() = runTest {
        settings.value = PlaybackSettings(defaultQuality = StreamQuality.entries.first { it != StreamQuality.AUTO })
        assertEquals(false, measuredAfterShowing(koi, movie))
    }

    @Test
    fun `账号不能转码视频时不量`() = runTest {
        assertEquals(false, measuredAfterShowing(koi.copy(permissions = PlaybackPermissions(remux = true, videoTranscoding = false, audioTranscoding = true)), movie))
    }

    @Test
    fun `播放页拿到刚读到的详情，过期或换了账号就拿不到`() = runTest {
        val prefetch = prefetch(this)
        prefetch.itemShown(koi, movie)
        assertEquals(movie, prefetch.recentDetail(koi, "movie"))
        assertNull(prefetch.recentDetail(xiaohong, "movie"))
        assertNull(prefetch.recentDetail(koi, "other"))

        clock += DefaultPlaybackPrefetch.RECENT_MS
        assertNull(prefetch.recentDetail(koi, "movie"))
    }

    @Test
    fun `剧集本身不能播放，不记它的详情`() = runTest {
        val prefetch = prefetch(this)
        prefetch.itemShown(koi, series)
        assertNull(prefetch.recentDetail(koi, "series"))
    }

    private companion object {
        fun bitrateTestOnly(): PlaybackService = Proxy.newProxyInstance(
            PlaybackService::class.java.classLoader,
            arrayOf(PlaybackService::class.java),
        ) { _, method, args ->
            when (method.name) {
                "bitrateTestFile" -> RemoteFile("${(args[0] as Session).server.baseUrl}/Playback/BitrateTest?size=${args[1]}", emptyMap())
                else -> error("测试里用不到：${method.name}")
            }
        } as PlaybackService

        fun settingsOf(flow: MutableStateFlow<PlaybackSettings>): PlaybackSettingsRepository = Proxy.newProxyInstance(
            PlaybackSettingsRepository::class.java.classLoader,
            arrayOf(PlaybackSettingsRepository::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getSettings" -> flow
                else -> error("测试里用不到：${method.name}")
            }
        } as PlaybackSettingsRepository
    }
}
