package io.github.gladtbam.koi.core.data

import android.os.SystemClock
import android.util.Log
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.RemoteFile
import io.github.gladtbam.koi.core.model.Session
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 量到服务器的网速：用服务器的测速接口下载一段随机数据，看每秒收到多少比特。
 *
 * 先下一小段，很快下完时换大一段再量，免得 TCP 刚连上时的慢启动把结果拉低；每段最多下 [DEADLINE_MS]，
 * 网速慢时也就等这么久。同一台服务器 [CACHE_MS] 内不重复量：看完一集接着播下一集时不用再量。
 * 详情页打开时就先量好（见 [PlaybackPrefetch]），按播放时直接用。
 */
@Singleton
class BandwidthEstimator internal constructor(
    private val playbackService: PlaybackService,
    private val probe: BandwidthProbe,
    private val now: () -> Long,
    private val log: (String) -> Unit,
) {

    @Inject
    constructor(playbackService: PlaybackService) : this(
        playbackService,
        HttpBandwidthProbe,
        SystemClock::elapsedRealtime,
        { Log.i(TAG, it) },
    )

    private class Measurement(val bitsPerSecond: Long, val atMillis: Long)

    private val mutex = Mutex()
    private val measurements = HashMap<String, Measurement>()

    /** 到 [session] 的服务器的网速，每秒比特；量不出来时为 null。 */
    suspend fun estimate(session: Session): Long? = mutex.withLock {
        val key = session.server.baseUrl
        measurements[key]?.takeIf { now() - it.atMillis < CACHE_MS }?.let { return@withLock it.bitsPerSecond }
        val measured = measure(session) ?: return@withLock null
        measurements[key] = Measurement(measured, now())
        measured
    }

    private suspend fun measure(session: Session): Long? {
        var result: Long? = null
        for (size in TEST_SIZES) {
            val sample = try {
                probe.download(playbackService.bitrateTestFile(session, size), DEADLINE_MS)
            } catch (e: IOException) {
                log("测网速失败：${e.message}")
                break
            }
            if (sample.bytes < MIN_BYTES || sample.nanos <= 0) break
            result = sample.bytes * BITS_PER_BYTE * NANOS_PER_SECOND / sample.nanos
            log("测网速：${sample.bytes} 字节，${sample.nanos / 1_000_000} 毫秒，约 ${result / 1000} kbps")
            // 到了时限没下完，或者下了够久，结果就够准了
            if (sample.bytes < size || sample.nanos >= ENOUGH_NANOS) break
        }
        return result
    }

    companion object {
        private const val TAG = "BandwidthEstimator"

        /** 依次下这么大的几段。 */
        internal val TEST_SIZES = listOf(512 * 1024, 2 * 1024 * 1024, 8 * 1024 * 1024)

        /** 每段最多下这么久。 */
        internal const val DEADLINE_MS = 1_500L

        /** 一段下了这么久就不再换大的。 */
        internal const val ENOUGH_NANOS = 500_000_000L

        /** 收到的太少时量不准，不算。 */
        private const val MIN_BYTES = 16 * 1024L

        internal const val CACHE_MS = 30 * 60 * 1000L

        private const val BITS_PER_BYTE = 8L
        private const val NANOS_PER_SECOND = 1_000_000_000L
    }
}

/** 一次下载收到的字节数和用时。 */
internal data class ProbeSample(val bytes: Long, val nanos: Long)

internal fun interface BandwidthProbe {
    /** 下载 [file]，最多下 [deadlineMillis]；用时从收到响应头算起。连不上或者服务器出错时抛 [IOException]。 */
    suspend fun download(file: RemoteFile, deadlineMillis: Long): ProbeSample
}

private object HttpBandwidthProbe : BandwidthProbe {
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val BUFFER_BYTES = 64 * 1024

    override suspend fun download(file: RemoteFile, deadlineMillis: Long): ProbeSample = withContext(Dispatchers.IO) {
        val connection = URL(file.url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = deadlineMillis.toInt()
            connection.useCaches = false
            file.headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            connection.setRequestProperty("Cache-Control", "no-cache")
            // 随机数据压缩不了，也不要让中间的代理去压缩
            connection.setRequestProperty("Accept-Encoding", "identity")
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            val start = System.nanoTime()
            val deadline = start + deadlineMillis * 1_000_000
            var total = 0L
            val buffer = ByteArray(BUFFER_BYTES)
            connection.inputStream.use { input ->
                while (System.nanoTime() < deadline) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                }
            }
            ProbeSample(total, System.nanoTime() - start)
        } finally {
            connection.disconnect()
        }
    }
}
