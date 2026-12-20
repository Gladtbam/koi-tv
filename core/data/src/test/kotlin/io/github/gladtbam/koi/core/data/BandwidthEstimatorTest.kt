package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.RemoteFile
import io.github.gladtbam.koi.core.model.RemoteFont
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TranscodeRequest
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BandwidthEstimatorTest {

    private fun session(baseUrl: String = "https://nas") = Session(
        server = ServerInfo("srv-$baseUrl", "NAS", "10.11.0", ServerType.JELLYFIN, baseUrl),
        userId = "u1",
        userName = "koi",
        accessToken = "token",
    )

    /** 按网速 [bitsPerSecond] 下载：下不完时到时限为止。记下每次请求的大小。 */
    private class FakeNetwork(var bitsPerSecond: Long) : BandwidthProbe {
        val requested = mutableListOf<Int>()
        var fail = false

        override suspend fun download(file: RemoteFile, deadlineMillis: Long): ProbeSample {
            val size = file.url.substringAfter("size=").toInt()
            requested += size
            if (fail) throw IOException("连不上")
            val fullNanos = size * 8L * 1_000_000_000L / bitsPerSecond
            val deadlineNanos = deadlineMillis * 1_000_000L
            return if (fullNanos <= deadlineNanos) {
                ProbeSample(size.toLong(), fullNanos)
            } else {
                ProbeSample(bitsPerSecond * deadlineMillis / 1000 / 8, deadlineNanos)
            }
        }
    }

    private class Service : PlaybackService {
        override fun bitrateTestFile(session: Session, sizeBytes: Int) =
            RemoteFile("${session.server.baseUrl}/Playback/BitrateTest?size=$sizeBytes", mapOf("Authorization" to "t"))
        override suspend fun fallbackFonts(session: Session): ServerResult<List<RemoteFont>> = error("没用到")
        override fun fallbackFontFile(session: Session, name: String): RemoteFile = error("没用到")
        override fun directPlaySource(session: Session, itemId: String, version: MediaVersion): PlaybackSource = error("没用到")
        override suspend fun transcodeSource(session: Session, itemId: String, version: MediaVersion, request: TranscodeRequest) =
            error("没用到")
        override suspend fun playbackPermissions(session: Session): ServerResult<PlaybackPermissions> = error("没用到")
        override suspend fun stopTranscode(session: Session, playSessionId: String): ServerResult<Unit> = error("没用到")
        override suspend fun reportStart(session: Session, report: PlaybackReport): ServerResult<Unit> = error("没用到")
        override suspend fun uploadDiagnostics(session: Session, report: String): ServerResult<String> = error("没用到")
        override suspend fun mediaSegments(session: Session, itemId: String): ServerResult<List<MediaSegment>> = error("没用到")
        override suspend fun trickplayTile(session: Session, itemId: String, mediaSourceId: String, width: Int, index: Int) =
            error("没用到")
        override suspend fun reportProgress(session: Session, report: PlaybackReport): ServerResult<Unit> = error("没用到")
        override suspend fun reportStopped(session: Session, report: PlaybackReport): ServerResult<Unit> = error("没用到")
    }

    private var clock = 0L
    private fun estimator(network: FakeNetwork) = BandwidthEstimator(Service(), network, { clock }, {})

    @Test
    fun 网速快时换大的再量_三段都下完() = runTest {
        val network = FakeNetwork(400_000_000)
        assertEquals(400_000_000L, estimator(network).estimate(session()))
        assertEquals(BandwidthEstimator.TEST_SIZES, network.requested)
    }

    @Test
    fun 网速慢时第一段到了时限就停() = runTest {
        val network = FakeNetwork(1_000_000)
        assertEquals(1_000_000L, estimator(network).estimate(session()))
        assertEquals(listOf(BandwidthEstimator.TEST_SIZES.first()), network.requested)
    }

    @Test
    fun 一段下了够久就不再换大的() = runTest {
        // 2 MB 要 0.67 秒，过了半秒，不再下 8 MB
        val network = FakeNetwork(25_000_000)
        assertEquals(25_000_000L, estimator(network).estimate(session()))
        assertEquals(BandwidthEstimator.TEST_SIZES.take(2), network.requested)
    }

    @Test
    fun 量不出来时为空_下次再量() = runTest {
        val network = FakeNetwork(50_000_000).apply { fail = true }
        val estimator = estimator(network)
        assertNull(estimator.estimate(session()))
        network.fail = false
        assertEquals(50_000_000L, estimator.estimate(session()))
    }

    @Test
    fun 十分钟内用上次的结果_每台服务器分开量() = runTest {
        val network = FakeNetwork(1_000_000)
        val estimator = estimator(network)
        assertEquals(1_000_000L, estimator.estimate(session()))
        network.bitsPerSecond = 2_000_000
        clock += BandwidthEstimator.CACHE_MS - 1
        assertEquals(1_000_000L, estimator.estimate(session()))
        assertEquals(2_000_000L, estimator.estimate(session("https://other")))
        clock += 1
        assertEquals(2_000_000L, estimator.estimate(session()))
        assertEquals(3, network.requested.size)
    }
}
