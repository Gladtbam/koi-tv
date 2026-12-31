package io.github.gladtbam.koi.core.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.model.Connections
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URISyntaxException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * 用户自己填的 GitHub 镜像，检查更新、下载安装包和字体包时直接连不上 GitHub 就经过它。Koi 不自带镜像。
 * 用的是 gh-proxy 这类镜像通行的写法：镜像地址后面接上完整的原地址。
 *
 * 镜像看得到电视的 IP 地址和下载了什么，但换不了内容：安装包核对签名，字体包核对 SHA-256。
 */
@Singleton
class DownloadMirror @Inject constructor(
    @ApplicationContext context: Context,
    private val connections: Connections = Connections.System,
) {
    private val prefs = context.getSharedPreferences("koi_mirror", Context.MODE_PRIVATE)

    private val _address = MutableStateFlow(prefs.getString(KEY_ADDRESS, null))

    /** 填好的镜像地址，末尾没有斜杠；没填时为 null。 */
    val address: StateFlow<String?> = _address.asStateFlow()

    /** [address] 要先用 [normalizeMirrorAddress] 整理过；null 是不用镜像。 */
    fun set(address: String?) {
        prefs.edit { if (address == null) remove(KEY_ADDRESS) else putString(KEY_ADDRESS, address) }
        _address.value = address
    }

    /** 经过镜像 [address] 能不能下载 GitHub 发布里的文件：试着下一个很小的。 */
    suspend fun works(address: String): Boolean = withContext(Dispatchers.IO) {
        try {
            connections.toDownload("$address/$PROBE_URL").openDownload().use { input ->
                val start = ByteArray(PROBE_SHA256_CHARS)
                var read = 0
                while (read < start.size) {
                    val count = input.read(start, read, start.size - read)
                    if (count < 0) break
                    read += count
                }
                // 有的镜像出错时照样返回 200 和一个网页
                read == start.size && start.all { it.toInt().toChar() in '0'..'9' || it.toInt().toChar() in 'a'..'f' }
            }
        } catch (e: IOException) {
            Log.w(TAG, "镜像连不上", e)
            false
        }
    }

    private companion object {
        const val TAG = "DownloadMirror"
        const val KEY_ADDRESS = "address"

        /** 最新正式版的校验值文件，几百个字节，开头是一个 SHA-256。 */
        const val PROBE_URL = "https://github.com/Gladtbam/koi-tv/releases/latest/download/SHA256SUMS"
        const val PROBE_SHA256_CHARS = 64
    }
}

/**
 * 把填的 [text] 整理成镜像地址：没写协议时当作 HTTPS，去掉末尾的斜杠，后面已经接了 GitHub 地址的只留前面。
 * 不是网址时返回 null。
 */
fun normalizeMirrorAddress(text: String): String? {
    val match = MIRROR_ADDRESS.matchEntire(text.trim()) ?: return null
    val scheme = match.groupValues[1].lowercase().ifEmpty { "https" }
    val rest = match.groupValues[2].substringBefore("/https:/").substringBefore("/http:/").trimEnd('/')
    val address = "$scheme://$rest"
    return try {
        val uri = URI(address)
        address.takeIf {
            !uri.host.isNullOrEmpty() && uri.userInfo == null && uri.query == null && uri.fragment == null
        }
    } catch (_: URISyntaxException) {
        null
    }
}

/** 协议可以不写；主机名或 [IPv6]，可以带端口和路径。 */
private val MIRROR_ADDRESS =
    Regex("""(?:(https?)://)?((?:\[[0-9a-f:.]+]|[^\s:/\[\]]+)(?::\d+)?(?:/\S*)?)""", RegexOption.IGNORE_CASE)

/**
 * 向 GitHub 发请求：先直接连，连不上时再经过镜像 [mirror]；没填镜像时只直接连。
 * 一个域名直接连不上、经过镜像却可以时，这次打开期间先走镜像，不用每次都等超时。
 */
internal class MirroredRequests(
    private val mirror: () -> String?,
    private val log: (String, Throwable?) -> Unit,
    private val elapsedMillis: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val blockedHosts: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * 对 [url] 执行 [request]，它抛 [IOException] 时换一条路再试一次。
     * 有的镜像出错时照样返回 200 和一个网页：经过镜像拿到的内容不对时 [request] 也要抛 [IOException]，
     * 不然会当成镜像可用，以后一直先走它。
     */
    inline fun <T> run(url: String, request: (url: String, viaMirror: Boolean) -> T): T {
        val mirrored = mirror()?.let { "$it/$url" } ?: return request(url, false)
        val host = URI(url).host
        val mirrorFirst = host in blockedHosts
        try {
            return if (mirrorFirst) request(mirrored, true) else request(url, false)
        } catch (e: IOException) {
            log(if (mirrorFirst) "经过镜像失败，直接连 $host" else "直接连不上 $host，经过镜像", e)
        }
        val result = if (mirrorFirst) request(url, false) else request(mirrored, true)
        if (mirrorFirst) blockedHosts -= host else blockedHosts += host
        return result
    }

    /**
     * 用 [open] 打开 [url] 下载，核对见 [downloadVerified]。填了镜像时，直接连但很慢也算连不上；
     * 镜像也不行时再直接下，慢也下完。
     */
    suspend fun download(
        url: String,
        open: (url: String) -> InputStream,
        target: File,
        expectedBytes: Long,
        sha256: String,
        onProgress: (receivedBytes: Long) -> Unit,
    ): DownloadCheck {
        var mirrorFailed = mirror() == null
        var tooSlow = false

        suspend fun fetch(address: String, guarded: Boolean): DownloadCheck {
            onProgress(0)
            return open(address).use { input ->
                val source = if (guarded) SlowStartGuard(input, elapsedMillis) { tooSlow = true } else input
                downloadVerified(source, target, expectedBytes, sha256, onProgress = onProgress)
            }
        }

        return try {
            run(url) { address, viaMirror ->
                if (!viaMirror) return@run fetch(address, guarded = !mirrorFailed)
                try {
                    fetch(address, guarded = false).also {
                        if (it == DownloadCheck.MISMATCH) throw IOException("镜像给的文件不对")
                    }
                } catch (e: IOException) {
                    mirrorFailed = true
                    throw e
                }
            }
        } catch (e: IOException) {
            if (!tooSlow) throw e
            log("镜像也不行，直接下载", e)
            fetch(url, guarded = false)
        }
    }
}

/** 开头 [WINDOW_MS] 里收到的太少时抛 [IOException]，好早点换镜像。只看开头：快下完了再从头来不划算。 */
private class SlowStartGuard(
    input: InputStream,
    private val elapsedMillis: () -> Long,
    private val onTooSlow: () -> Unit,
) : FilterInputStream(input) {
    private val startedAt = elapsedMillis()
    private var received = 0L
    private var passed = false

    override fun read(): Int = super.read().also { if (it >= 0) count(1) }

    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count(it) }

    private fun count(bytes: Int) {
        if (passed) return
        received += bytes
        val elapsed = elapsedMillis() - startedAt
        if (elapsed < WINDOW_MS) return
        passed = true
        if (received * 1000 / elapsed < MIN_BYTES_PER_SECOND) {
            onTooSlow()
            throw IOException("太慢：${elapsed / 1000} 秒只收到 $received 字节")
        }
    }

    private companion object {
        const val WINDOW_MS = 15_000L
        const val MIN_BYTES_PER_SECOND = 100 * 1024L
    }
}
