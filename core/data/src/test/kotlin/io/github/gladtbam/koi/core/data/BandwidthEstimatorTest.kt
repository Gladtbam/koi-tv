package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.AccountInfo
import io.github.gladtbam.koi.core.model.Bandwidth
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.RemoteFile
import io.github.gladtbam.koi.core.model.RemoteFont
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TranscodeRequest
import io.github.gladtbam.koi.core.model.TrickplayInfo
import java.io.IOException
import java.net.URL
import java.time.Instant
import kotlin.math.abs
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BandwidthEstimatorTest {

    private fun session(baseUrl: String = "https://nas") = Session(
        server = ServerInfo("srv-$baseUrl", "NAS", "10.11.0", ServerType.JELLYFIN, baseUrl),
        userId = "u1",
        userName = "koi",
        accessToken = "token",
    )

    /**
     * 按网速 [bitsPerSecond] 下载，每 10 毫秒记一次进度，下完或到时限为止；开头 [rampMillis] 内只有 [rampBitsPerSecond]。
     * 记下每次请求的大小。
     */
    private class FakeNetwork(
        var bitsPerSecond: Long,
        val rampMillis: Long = 0,
        val rampBitsPerSecond: Long = bitsPerSecond,
    ) : BandwidthProbe {
        val requested = mutableListOf<Int>()
        val addresses = mutableSetOf<String>()
        var fail = false

        /** 每次来回的毫秒数。 */
        var roundTrips = listOf(90L, 21L, 60L, 20L, 22L, 19L)

        override suspend fun roundTrips(file: RemoteFile, count: Int): List<Long> {
            if (fail) throw IOException("连不上")
            assertEquals(count, roundTrips.size)
            return roundTrips.map { it * 1_000_000 }
        }

        override suspend fun download(file: RemoteFile, deadlineMillis: Long): List<ProbeProgress> {
            val size = file.url.substringAfter("size=").toInt()
            requested += size
            addresses += file.url.substringBefore("/Playback")
            if (fail) throw IOException("连不上")
            val progress = mutableListOf<ProbeProgress>()
            var bytes = 0.0
            var millis = 0L
            while (bytes < size && millis < deadlineMillis) {
                val rate = if (millis < rampMillis) rampBitsPerSecond else bitsPerSecond
                bytes = minOf(size.toDouble(), bytes + rate / 8.0 / 100)
                millis += 10
                progress += ProbeProgress(millis * 1_000_000, bytes.toLong())
            }
            return progress
        }
    }

    private class Service : PlaybackService {
        override fun bitrateTestFile(session: Session, sizeBytes: Int) =
            RemoteFile("${session.server.baseUrl}/Playback/BitrateTest?size=$sizeBytes", mapOf("Authorization" to "t"))
        override suspend fun fallbackFonts(session: Session): ServerResult<List<RemoteFont>> = error("没用到")
        override fun fallbackFontFile(session: Session, name: String): RemoteFile = error("没用到")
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

    private var clock = 0L
    private fun estimator(network: FakeNetwork) = BandwidthEstimator(Service(), network, { clock })

    private fun assertAbout(expected: Long, actual: Bandwidth?) = assertAbout(expected, actual?.total)

    private fun assertAbout(expected: Long, actual: Long?) {
        assertTrue("$actual 和 $expected 差太多", actual != null && abs(actual - expected) <= expected / 25)
    }

    @Test
    fun 延迟不算建立连接的那一次_偶尔慢一次也不影响() = runTest {
        val network = FakeNetwork(1_000_000)
        assertEquals(21L, estimator(network).latencyMillis(session()))
        // 局域网里不到一毫秒，写成一毫秒
        network.roundTrips = List(BandwidthEstimator.ROUND_TRIPS) { 0L }
        assertEquals(1L, estimator(network).latencyMillis(session()))
        network.fail = true
        assertNull(estimator(network).latencyMillis(session()))
    }

    @Test
    fun 网速很快时快下完了卡一下_不会算成很慢() {
        val size = 4L * 1024 * 1024
        // 95 毫秒收到绝大部分，卡了一下，最后一点到 200 毫秒才收到
        val hiccup = (1..19).map { ProbeProgress(it * 5_000_000L, (size - 190_000) * it / 19) } +
            ProbeProgress(200_000_000, size)
        assertAbout(size * 8 * 5, BandwidthEstimator.steadyBitsPerSecond(hiccup))
        // 下得久的仍然只算后一半：开头突然很快、后来一直被限速的，按限速算
        val throttled = listOf(ProbeProgress(100_000_000, size)) +
            (2..20).map { ProbeProgress(it * 100_000_000L, size + 125_000L * (it - 1)) }
        assertAbout(10_000_000, BandwidthEstimator.steadyBitsPerSecond(throttled))
    }

    @Test
    fun 重新量时不用以前的结果_之后都用新的() = runTest {
        val network = FakeNetwork(20_000_000)
        val estimator = estimator(network)
        estimator.estimate(session())
        network.bitsPerSecond = 50_000_000
        assertAbout(20_000_000L, estimator.estimate(session()))
        assertAbout(50_000_000L, estimator.remeasure(session()))
        assertAbout(50_000_000L, estimator.recent(session()))
        // 这次量不出来时还留着上次的
        network.fail = true
        assertNull(estimator.remeasure(session()))
        assertAbout(50_000_000L, estimator.recent(session()))
    }

    @Test
    fun 网速快时提前下完_只下一段() = runTest {
        val network = FakeNetwork(400_000_000)
        assertAbout(400_000_000L, estimator(network).estimate(session()))
        assertEquals(listOf(BandwidthEstimator.TEST_SIZE), network.requested)
    }

    @Test
    fun 网速慢时到了时限就停() = runTest {
        val network = FakeNetwork(1_000_000)
        assertAbout(1_000_000L, estimator(network).estimate(session()))
        assertEquals(listOf(BandwidthEstimator.TEST_SIZE), network.requested)
    }

    @Test
    fun 开头爬升的那段不算() = runTest {
        // 经过 CDN 时开头一秒只有几 Mbps，之后才到稳定速度；只看平均会低估十几倍
        val network = FakeNetwork(100_000_000, rampMillis = 1_000, rampBitsPerSecond = 5_000_000)
        assertAbout(100_000_000L, estimator(network).estimate(session()))
    }

    @Test
    fun 收到的太少时量不出来() {
        assertNull(BandwidthEstimator.steadyBitsPerSecond(emptyList()))
        assertNull(BandwidthEstimator.steadyBitsPerSecond(listOf(ProbeProgress(500_000_000, 1_000))))
        // 后一半里几乎没收到数据时用整段的平均
        assertEquals(
            8_000_800L,
            BandwidthEstimator.steadyBitsPerSecond(
                listOf(ProbeProgress(400_000_000, 1_000_000), ProbeProgress(1_000_000_000, 1_000_100)),
            ),
        )
    }

    @Test
    fun 量不出来时为空_下次再量() = runTest {
        val network = FakeNetwork(50_000_000).apply { fail = true }
        val estimator = estimator(network)
        assertNull(estimator.estimate(session()))
        network.fail = false
        assertEquals(50_000_000L, estimator.estimate(session())?.total)
    }

    @Test
    fun 只要量过的时不去量() = runTest {
        val network = FakeNetwork(1_000_000)
        val estimator = estimator(network)
        assertNull(estimator.recent(session()))
        estimator.estimate(session())
        assertEquals(1_000_000L, estimator.recent(session())?.total)
        clock += BandwidthEstimator.CACHE_MS
        assertNull(estimator.recent(session()))
        assertEquals(1, network.requested.size)
    }

    @Test
    fun 有效期内用上次的结果_每台服务器分开量() = runTest {
        val network = FakeNetwork(1_000_000)
        val estimator = estimator(network)
        assertEquals(1_000_000L, estimator.estimate(session())?.total)
        network.bitsPerSecond = 2_000_000
        clock += BandwidthEstimator.CACHE_MS - 1
        assertEquals(1_000_000L, estimator.estimate(session())?.total)
        assertEquals(2_000_000L, estimator.estimate(session("https://other"))?.total)
        clock += 1
        assertEquals(2_000_000L, estimator.estimate(session())?.total)
        assertEquals(3, network.requested.size)
    }

    @Test
    fun `允许多连接加载的服务器同时下几段，加起来算，和只用一个连接的分开记`() = runTest {
        val network = FakeNetwork(bitsPerSecond = 20_000_000)
        val estimator = estimator(network)
        val single = session()
        val parallel = single.copy(server = single.server.copy(parallelLoading = true))
        assertAbout(20_000_000, estimator.estimate(single))
        assertAbout(20_000_000L * BandwidthEstimator.PARALLEL_PROBES, estimator.estimate(parallel))
        // 转码的流只能用一个连接读，画质按这个选
        assertAbout(20_000_000, estimator.recent(parallel)?.single)
        assertAbout(20_000_000, estimator.recent(single))
        network.fail = true
        assertNull(estimator.remeasure(parallel))
    }

    @Test
    fun `播放中卡住时量的不留着，几个连接加起来算`() = runTest {
        val network = FakeNetwork(bitsPerSecond = 5_000_000)
        val estimator = estimator(network)
        assertAbout(5_000_000, estimator.measureNow(session(), parallel = false))
        assertAbout(5_000_000L * BandwidthEstimator.PARALLEL_PROBES, estimator.measureNow(session(), parallel = true))
        assertNull(estimator.recent(session()))
        network.fail = true
        assertNull(estimator.measureNow(session(), parallel = false))
        assertNull(estimator.measureNow(session(), parallel = true))
    }

    @Test
    fun `播放中换过地址时，按现在用的地址量，也用它量过的`() = runTest {
        val network = FakeNetwork(bitsPerSecond = 50_000_000)
        val routes = object : ServerRoutes {
            override fun headersFor(server: URL, current: URL): List<ServerHeader> = emptyList()
            override fun inUse(url: URL): URL = if (url.host == "nas") URL("https://away") else url
        }
        val estimator = BandwidthEstimator(Service(), network, { clock }, routes)
        assertAbout(50_000_000, estimator.measureNow(session("https://nas"), parallel = false))
        assertEquals(setOf("https://away"), network.addresses)

        assertNull(estimator.recent(session("https://nas")))
        estimator.estimate(session("https://away"))
        assertAbout(50_000_000, estimator.recent(session("https://nas")))
    }

    @Test
    fun `一个连接就足够快时不再量几个连接的`() = runTest {
        val network = FakeNetwork(bitsPerSecond = 400_000_000)
        val session = session()
        assertAbout(
            400_000_000,
            estimator(network).estimate(session.copy(server = session.server.copy(parallelLoading = true))),
        )
        assertEquals(1, network.requested.size)
    }
}
