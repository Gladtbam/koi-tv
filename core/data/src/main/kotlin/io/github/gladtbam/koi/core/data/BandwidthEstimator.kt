package io.github.gladtbam.koi.core.data

import android.os.SystemClock
import android.util.Log
import io.github.gladtbam.koi.core.model.Bandwidth
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.RemoteFile
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.openServerConnection
import io.github.gladtbam.koi.core.model.serverUrl
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 有效期内量过的到服务器的网速；没量过时为 null，不去量。 */
fun interface RecentBandwidth {
    suspend fun recent(session: Session): Bandwidth?
}

/**
 * 量到服务器的网速：用服务器的测速接口下载一段 [TEST_SIZE] 的随机数据，最多下 [DEADLINE_MS]。
 *
 * 新连接刚开始时速度要逐步爬升，经过 CDN 时开头一秒左右可能只有稳定速度的零头，所以只算后一半时间里收到的数据。
 * 提前下完时同样只算后一半；不到 [SHORT_NANOS] 就下完的，后一半太短，电视卡一下就差很多，整段的平均更快时用平均。
 * 同一台服务器 [CACHE_MS] 内不重复量：看完一集接着播下一集时不用再量。
 * 允许多连接加载的服务器（见 [ServerInfo.parallelLoading]）量两次：先用一个连接，再同时下几段加起来算。
 * 详情页打开时就先量好（见 [PlaybackPrefetch]），按播放时直接用。
 */
@Singleton
class BandwidthEstimator internal constructor(
    private val playbackService: PlaybackService,
    private val probe: BandwidthProbe,
    private val now: () -> Long,
    private val routes: ServerRoutes = ServerRoutes { _, _ -> emptyList() },
) : RecentBandwidth {

    @Inject
    constructor(playbackService: PlaybackService, routes: ServerRoutes) : this(
        playbackService,
        HttpBandwidthProbe(routes),
        SystemClock::elapsedRealtime,
        routes,
    )

    /** 记量过的网速用：换了地址、代理，或者允不允许多连接，结果都不一样。 */
    private data class Route(val address: String, val proxy: ServerProxy?, val parallel: Boolean)

    private fun routeTo(server: ServerInfo) =
        Route(server.baseUrl, serverUrl(server.baseUrl)?.let(routes::proxyFor), server.parallelLoading)

    /** 播放中换过地址时，会话里还是旧的。 */
    private fun Session.atCurrentAddress(): Session {
        val address = serverUrl(server.baseUrl)?.let(routes::inUse)?.toString() ?: return this
        return if (address == server.baseUrl) this else copy(server = server.copy(baseUrl = address))
    }

    private class Measurement(val bandwidth: Bandwidth, val atMillis: Long)

    private val mutex = Mutex()
    private val measurements = HashMap<Route, Measurement>()

    /** 到 [session] 的服务器的网速；量不出来时为 null。 */
    suspend fun estimate(session: Session): Bandwidth? = mutex.withLock { valid(session) ?: measureAndKeep(session) }

    /** 不管有没有量过，重新量一次。之后播放时也用这次的结果。 */
    suspend fun remeasure(session: Session): Bandwidth? = mutex.withLock { measureAndKeep(session) }

    /**
     * 现在就量一次有多快，[parallel] 时是几个连接加起来的。播放中卡住时用：影片还在下，量到的可能偏低，所以结果不留着；
     * 也不占着 [mutex]，免得换音轨时等 [recent]。
     */
    suspend fun measureNow(session: Session, parallel: Boolean): Long? =
        session.atCurrentAddress().let { if (parallel) measureTogether(it) else measureOnce(it) }

    private suspend fun measureAndKeep(session: Session): Bandwidth? =
        measure(session)?.also { measurements[routeTo(session.server)] = Measurement(it, now()) }

    override suspend fun recent(session: Session): Bandwidth? = mutex.withLock { valid(session.atCurrentAddress()) }

    private fun valid(session: Session): Bandwidth? =
        measurements[routeTo(session.server)]?.takeIf { now() - it.atMillis < CACHE_MS }?.bandwidth

    /** 到服务器的延迟，毫秒：连上以后来回几次，取中间的一次。连不上时为 null。 */
    suspend fun latencyMillis(session: Session): Long? = try {
        // 第一次包括建立连接，不算
        val times =
            probe.roundTrips(playbackService.bitrateTestFile(session, sizeBytes = 1), ROUND_TRIPS).drop(1).sorted()
        (times[times.size / 2] / 1_000_000.0).roundToLong().coerceAtLeast(1)
    } catch (e: IOException) {
        Log.i(TAG, "测延迟失败：${e.message}")
        null
    }

    private suspend fun measure(session: Session): Bandwidth? {
        val single = measureOnce(session) ?: return null
        if (!session.server.parallelLoading || single >= FAST_ENOUGH) return Bandwidth(single)
        return Bandwidth(total = maxOf(single, measureTogether(session) ?: 0), single = single)
    }

    /** 几个连接同时下，加起来有多快。个别连接被服务器拒绝时，只算连上的。 */
    private suspend fun measureTogether(session: Session): Long? =
        coroutineScope { List(PARALLEL_PROBES) { async { measureOnce(session) } }.awaitAll() }
            .filterNotNull().takeIf { it.isNotEmpty() }?.sum()

    private suspend fun measureOnce(session: Session): Long? {
        val progress = try {
            probe.download(playbackService.bitrateTestFile(session, TEST_SIZE), DEADLINE_MS)
        } catch (e: IOException) {
            Log.i(TAG, "测网速失败：${e.message}")
            return null
        }
        val end = progress.lastOrNull()
        val result = steadyBitsPerSecond(progress)
        if (end != null) {
            Log.i(TAG, "测网速：${end.bytes} 字节，${end.nanos / 1_000_000} 毫秒，后一半约 ${(result ?: 0) / 1000} kbps")
        }
        return result
    }

    companion object {
        private const val TAG = "BandwidthEstimator"

        /** 下这么大一段。网速够快时提前下完。 */
        internal const val TEST_SIZE = 16 * 1024 * 1024

        /** 最多下这么久。 */
        internal const val DEADLINE_MS = 2_000L

        /** 收到的太少时量不准，不算。 */
        private const val MIN_BYTES = 16 * 1024L

        internal const val CACHE_MS = 30 * 60 * 1000L

        internal const val ROUND_TRIPS = 6

        /** 播放时最多 4 个连接，每一块都要重新请求，大约顶 3 个一直下载的。 */
        internal const val PARALLEL_PROBES = 3

        /** 一个连接就有这么快时，什么片子都够了，不用再量几个连接的。 */
        internal const val FAST_ENOUGH = 200_000_000L

        private const val SHORT_NANOS = 500_000_000L

        private const val BITS_PER_BYTE = 8L
        private const val NANOS_PER_SECOND = 1_000_000_000L

        /** 后一半时间里的速度，每秒比特；收到的太少时为 null。 */
        internal fun steadyBitsPerSecond(progress: List<ProbeProgress>): Long? {
            val end = progress.lastOrNull() ?: return null
            if (end.bytes < MIN_BYTES || end.nanos <= 0) return null
            val from = progress.lastOrNull { it.nanos <= end.nanos / 2 } ?: ProbeProgress(0, 0)
            val bytes = end.bytes - from.bytes
            val nanos = end.nanos - from.nanos
            val average = end.bytes * BITS_PER_BYTE * NANOS_PER_SECOND / end.nanos
            // 后一半里几乎没收到数据（比如一次读就拿到了全部），只能用整段的平均
            if (bytes < MIN_BYTES || nanos <= 0) return average
            val steady = bytes * BITS_PER_BYTE * NANOS_PER_SECOND / nanos
            return if (end.nanos < SHORT_NANOS) maxOf(average, steady) else steady
        }
    }
}

/** 下载进度：从收到响应头起 [nanos] 时，累计收到 [bytes] 字节。 */
internal data class ProbeProgress(val nanos: Long, val bytes: Long)

internal interface BandwidthProbe {
    /**
     * 下载 [file]，最多下 [deadlineMillis]，返回每次读到数据后的进度，按时间先后排列，最后一个是结束时。
     * 用时从收到响应头算起。连不上或者服务器出错时抛 [IOException]。
     */
    suspend fun download(file: RemoteFile, deadlineMillis: Long): List<ProbeProgress>

    /** 用同一个连接请求 [count] 次很小的 [file]，返回每次从发出请求到收到响应头的纳秒数。出错时抛 [IOException]。 */
    suspend fun roundTrips(file: RemoteFile, count: Int): List<Long>
}

private class HttpBandwidthProbe(private val routes: ServerRoutes) : BandwidthProbe {

    override suspend fun download(file: RemoteFile, deadlineMillis: Long): List<ProbeProgress> =
        withContext(Dispatchers.IO) {
            val connection = open(file, readTimeoutMillis = deadlineMillis.toInt())
            try {
                val code = connection.responseCode
                if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
                val start = System.nanoTime()
                val deadline = start + deadlineMillis * 1_000_000
                var total = 0L
                val buffer = ByteArray(BUFFER_BYTES)
                val progress = ArrayList<ProbeProgress>()
                connection.inputStream.use { input ->
                    while (System.nanoTime() < deadline) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        progress += ProbeProgress(System.nanoTime() - start, total)
                    }
                }
                progress
            } finally {
                connection.disconnect()
            }
        }

    override suspend fun roundTrips(file: RemoteFile, count: Int): List<Long> = withContext(Dispatchers.IO) {
        List(count) {
            ensureActive()
            val start = System.nanoTime()
            val connection = open(file, readTimeoutMillis = CONNECT_TIMEOUT_MS)
            val code = connection.responseCode
            val nanos = System.nanoTime() - start
            if (code != HttpURLConnection.HTTP_OK) {
                connection.disconnect()
                throw IOException("HTTP $code")
            }
            // 读完内容、不断开，下一次才会接着用这个连接
            connection.inputStream.use { it.readBytes() }
            nanos
        }
    }

    private fun open(file: RemoteFile, readTimeoutMillis: Int): HttpURLConnection = // 测的就是这个地址，断了也不换成别的
        openServerConnection(URL(file.url), file.headers, routes, exactly = true) { connection ->
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = readTimeoutMillis
            connection.useCaches = false
            connection.setRequestProperty("Cache-Control", "no-cache")
            // 随机数据压缩不了，也不要让中间的代理去压缩
            connection.setRequestProperty("Accept-Encoding", "identity")
        }.connection

    private companion object {
        const val CONNECT_TIMEOUT_MS = 5_000
        const val BUFFER_BYTES = 64 * 1024
    }
}
