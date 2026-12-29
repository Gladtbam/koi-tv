package io.github.gladtbam.koi.core.data

import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** [downloadVerified] 的结果。 */
internal enum class DownloadCheck {
    /** 大小和 SHA-256 都对。 */
    OK,

    /** 比说好的大，或者下完了大小、SHA-256 对不上。 */
    MISMATCH,

    /** 写不进文件，一般是存储空间满了。 */
    WRITE_FAILED,
}

/**
 * 把 [input] 存到 [target]，边存边算 SHA-256，下载固定版本的文件（字体包、更新安装包）用。
 * 比 [expectedBytes] 多一个字节就停下。每多收到 [progressStepBytes] 调一次 [onProgress]。
 *
 * 读的错误（网络断了）照常抛 [IOException]；写的错误另外返回 [DownloadCheck.WRITE_FAILED]，
 * 不然存储满了会被当成网络问题。出错时 [target] 里可能留着一部分，由调用方删掉。
 */
internal suspend fun downloadVerified(
    input: InputStream,
    target: File,
    expectedBytes: Long,
    sha256: String,
    progressStepBytes: Long = DEFAULT_PROGRESS_STEP_BYTES,
    onProgress: (receivedBytes: Long) -> Unit = {},
): DownloadCheck {
    val digest = MessageDigest.getInstance("SHA-256")
    var received = 0L
    var reported = 0L
    val output: OutputStream = try {
        target.outputStream()
    } catch (e: IOException) {
        return DownloadCheck.WRITE_FAILED
    }
    output.use {
        val buffer = ByteArray(BUFFER_BYTES)
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read < 0) break
            received += read
            if (received > expectedBytes) return DownloadCheck.MISMATCH
            digest.update(buffer, 0, read)
            try {
                output.write(buffer, 0, read)
            } catch (e: IOException) {
                return DownloadCheck.WRITE_FAILED
            }
            if (received - reported >= progressStepBytes) {
                reported = received
                onProgress(received)
            }
        }
    }
    val hex = digest.digest().joinToString("") { "%02x".format(it) }
    return if (received == expectedBytes && hex.equals(sha256, ignoreCase = true)) {
        DownloadCheck.OK
    } else {
        DownloadCheck.MISMATCH
    }
}

private const val BUFFER_BYTES = 64 * 1024
private const val DEFAULT_PROGRESS_STEP_BYTES = 256 * 1024L

/** 用系统自带的 HttpURLConnection：只是下载字体包和检查更新的几个请求，不为它们带上 OkHttp。会跟随跳转。 */
internal fun httpConnection(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
    connectTimeout = 15_000
    readTimeout = 30_000
    // 系统默认的 User-Agent 里有电视的型号和 Android 版本，不用告诉对方
    setRequestProperty("User-Agent", "Koi")
}

/** 打开要下载的文件，关掉流时一起断开连接；不是 200 时抛 [IOException]。 */
internal fun HttpURLConnection.openDownload(): InputStream {
    val code = responseCode
    if (code != HttpURLConnection.HTTP_OK) {
        disconnect()
        throw IOException("HTTP $code")
    }
    return object : FilterInputStream(inputStream) {
        override fun close() {
            try {
                super.close()
            } finally {
                disconnect()
            }
        }
    }
}
