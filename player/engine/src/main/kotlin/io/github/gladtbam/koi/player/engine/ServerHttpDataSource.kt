package io.github.gladtbam.koi.player.engine

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.HttpUtil
import androidx.media3.datasource.TransferListener
import io.github.gladtbam.koi.core.model.ServerConnection
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.openServerConnection
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * 从服务器读视频、字幕和字体。和 Media3 的 DefaultHttpDataSource 一样用系统的 HttpURLConnection，行为也照着它，
 * 只有一点不同：登录请求头 [credentials] 和用户填的请求头 [serverRoutes] 只发给 [server] 自己。DefaultHttpDataSource 跟随重定向时每跳一次都把
 * 所有请求头重新带上，服务器前面有把视频转到网盘、CDN 的代理时，令牌就到了别人手里。
 *
 * 只支持 GET，Koi 播放时用不到别的。
 */
@OptIn(UnstableApi::class)
internal class ServerHttpDataSource(
    private val server: URL?,
    private val credentials: Map<String, String>,
    private val serverRoutes: ServerRoutes,
    private val userAgent: String,
    private val connectTimeoutMs: Int,
    private val readTimeoutMs: Int,
    /** 播别的设备给的地址时为 true：不连电视自己，只给本机用的服务不该能从别的设备上碰到。 */
    private val refusesThisDevice: Boolean = false,
    /** 要的是文件中间的一段时，服务器必须只给那一段，不能从头给、由这里跳过去。 */
    private val partialOnly: Boolean = false,
) : BaseDataSource(/* isNetwork = */ true),
    HttpDataSource {

    private var dataSpec: DataSpec? = null

    private var connection: HttpURLConnection? = null

    /** 正在用的连接，还没连上的也算。别的线程用 [cancel] 断开它。 */
    @Volatile
    private var active: HttpURLConnection? = null

    @Volatile
    private var cancelled = false

    /** 打开后，内容是不是 [server] 自己给的；被转到网盘、CDN 时为 false。 */
    var fromServer = false
        private set

    /** 打开后，能不能从文件中间读。 */
    val acceptsRanges: Boolean
        get() = responseCode == HttpURLConnection.HTTP_PARTIAL ||
            connection?.getHeaderField("Accept-Ranges").equals("bytes", ignoreCase = true)

    private var input: InputStream? = null
    private var opened = false

    /** 还要读多少字节；不知道时为 [C.LENGTH_UNSET]。 */
    private var remaining = 0L

    /** Media3 或外面另外要加的请求头，不当作登录请求头，跳到哪里都带。 */
    private val extraHeaders = LinkedHashMap<String, String>()

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        remaining = 0
        transferInitializing(dataSpec)
        val result = try {
            connect(dataSpec)
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        }
        val connection = result.connection
        this.connection = connection
        fromServer = result.onServer
        val code = connection.responseCode
        if (code !in 200..299) {
            if (code == RANGE_NOT_SATISFIABLE &&
                dataSpec.position == HttpUtil.getDocumentSize(connection.getHeaderField("Content-Range"))
            ) {
                // 正好从末尾开始读：没有内容，不算出错
                opened = true
                transferStarted(dataSpec)
                return if (dataSpec.length != LENGTH_UNSET) dataSpec.length else 0
            }
            throw statusException(result, code, dataSpec)
        }

        if (partialOnly && code != HttpURLConnection.HTTP_PARTIAL) {
            throw HttpDataSource.HttpDataSourceException(
                IOException("服务器没有只给要的那一段"),
                dataSpec,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        }

        // 服务器不理会 Range 时从头返回，前面的要自己跳过
        val skip = if (code == HttpURLConnection.HTTP_OK && dataSpec.position != 0L) dataSpec.position else 0L
        val compressed = connection.getHeaderField("Content-Encoding").equals("gzip", ignoreCase = true)
        remaining = when {
            dataSpec.length != LENGTH_UNSET || compressed -> dataSpec.length
            else -> {
                val length = HttpUtil.getContentLength(
                    connection.getHeaderField("Content-Length"),
                    connection.getHeaderField("Content-Range"),
                )
                if (length != LENGTH_UNSET) length - skip else LENGTH_UNSET
            }
        }
        try {
            input = connection.inputStream.let { if (compressed) GZIPInputStream(it) else it }
            opened = true
            transferStarted(dataSpec)
            skipFully(skip, dataSpec)
        } catch (e: HttpDataSource.HttpDataSourceException) {
            throw e
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException(
                e,
                dataSpec,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        }
        return remaining
    }

    private fun connect(dataSpec: DataSpec): ServerConnection {
        val url = URL(dataSpec.uri.toString())
        return openServerConnection(url, credentials, serverRoutes, server ?: url) { connection ->
            active = connection
            if (cancelled) throw InterruptedIOException()
            // 每次连接前都看，重定向和 HLS 列表里的地址也一样
            if (refusesThisDevice &&
                pointsToThisDevice(connection.url.host, serverRoutes::lookup)
            ) {
                throw IOException("地址指向这台设备自己")
            }
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            extraHeaders.forEach(connection::setRequestProperty)
            dataSpec.httpRequestHeaders.forEach(connection::setRequestProperty)
            HttpUtil.buildRangeRequestHeader(dataSpec.position, dataSpec.length)?.let {
                connection.setRequestProperty("Range", it)
            }
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty(
                "Accept-Encoding",
                if (dataSpec.isFlagSet(DataSpec.FLAG_ALLOW_GZIP)) "gzip" else "identity",
            )
        }
    }

    private fun statusException(
        result: ServerConnection,
        code: Int,
        dataSpec: DataSpec,
    ): HttpDataSource.HttpDataSourceException {
        // 别的主机说没登录（比如网盘的链接过期了）和服务器上的账号无关，不能让播放页当成令牌失效
        if (code == HttpURLConnection.HTTP_UNAUTHORIZED && !result.onServer) {
            return HttpDataSource.HttpDataSourceException(
                "HTTP 401 from the redirect target",
                dataSpec,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        }
        val body = try {
            result.connection.errorStream?.use { it.readAtMost(MAX_ERROR_BODY_BYTES) } ?: ByteArray(0)
        } catch (_: IOException) {
            ByteArray(0)
        }
        val cause = if (code == RANGE_NOT_SATISFIABLE) {
            DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        } else {
            null
        }
        return HttpDataSource.InvalidResponseCodeException(
            code,
            result.connection.responseMessage,
            cause,
            result.connection.headerFields.withoutStatusLine(),
            dataSpec,
            body,
        )
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val wanted = if (remaining == LENGTH_UNSET) length else minOf(length.toLong(), remaining).toInt()
        val read = try {
            (input ?: return C.RESULT_END_OF_INPUT).read(buffer, offset, wanted)
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                checkNotNull(dataSpec),
                HttpDataSource.HttpDataSourceException.TYPE_READ,
            )
        }
        if (read < 0) return C.RESULT_END_OF_INPUT
        if (remaining != LENGTH_UNSET) remaining -= read
        bytesTransferred(read)
        return read
    }

    private fun skipFully(count: Long, dataSpec: DataSpec) {
        val buffer = ByteArray(SKIP_BUFFER_BYTES)
        var left = count
        while (left > 0) {
            val read = checkNotNull(input).read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            if (read < 0) {
                throw HttpDataSource.HttpDataSourceException(
                    EOFException(),
                    dataSpec,
                    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN,
                )
            }
            left -= read
            bytesTransferred(read)
        }
    }

    /** 断开连接，让正在连接或读的线程马上停下，以后不能再打开。可以在别的线程上调用，之后仍要由读的线程 [close]。 */
    fun cancel() {
        cancelled = true
        active?.disconnect()
    }

    override fun close() {
        try {
            input?.close()
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException(
                e,
                checkNotNull(dataSpec),
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                HttpDataSource.HttpDataSourceException.TYPE_CLOSE,
            )
        } finally {
            input = null
            connection?.disconnect()
            connection = null
            active = null
            dataSpec = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    /** 跳转之后是最后那个地址，HLS 按它算分段的地址。 */
    override fun getUri(): Uri? = connection?.let { Uri.parse(it.url.toString()) } ?: dataSpec?.uri

    override fun getResponseCode(): Int = connection?.responseCode ?: -1

    override fun getResponseHeaders(): Map<String, List<String>> =
        connection?.headerFields?.withoutStatusLine().orEmpty()

    override fun setRequestProperty(name: String, value: String) {
        extraHeaders[name] = value
    }

    override fun clearRequestProperty(name: String) {
        extraHeaders.remove(name)
    }

    override fun clearAllRequestProperties() = extraHeaders.clear()

    /** HttpURLConnection 把状态行放在 null 这个键下面，Media3 不接受 null。 */
    private fun Map<String?, List<String>>.withoutStatusLine(): Map<String, List<String>> =
        entries.mapNotNull { (name, values) -> name?.let { it to values } }.toMap()

    private fun InputStream.readAtMost(limit: Int): ByteArray {
        val buffer = ByteArray(limit)
        var size = 0
        while (size < limit) {
            val read = read(buffer, size, limit - size)
            if (read < 0) break
            size += read
        }
        return buffer.copyOf(size)
    }

    /** [serverUrl] 是账号的服务器地址；[credentials] 只发给它。 */
    class Factory(
        serverUrl: String?,
        private val credentials: Map<String, String>,
        private val serverRoutes: ServerRoutes,
        private val userAgent: String,
        private val connectTimeoutMs: Int,
        private val readTimeoutMs: Int,
        private val listener: TransferListener? = null,
        private val refusesThisDevice: Boolean = false,
    ) : HttpDataSource.Factory {

        private val server = serverUrl?.let(::URL)
        private var extraHeaders: Map<String, String> = emptyMap()

        override fun createDataSource(): HttpDataSource = createDataSource(partialOnly = false)

        fun createDataSource(partialOnly: Boolean): ServerHttpDataSource = ServerHttpDataSource(
            server,
            credentials,
            serverRoutes,
            userAgent,
            connectTimeoutMs,
            readTimeoutMs,
            refusesThisDevice,
            partialOnly,
        ).also { source ->
            extraHeaders.forEach(source::setRequestProperty)
            listener?.let(source::addTransferListener)
        }

        override fun setDefaultRequestProperties(
            defaultRequestProperties: Map<String, String>,
        ): HttpDataSource.Factory {
            extraHeaders = defaultRequestProperties
            return this
        }
    }

    private companion object {
        const val LENGTH_UNSET = C.LENGTH_UNSET.toLong()
        const val RANGE_NOT_SATISFIABLE = 416
        const val SKIP_BUFFER_BYTES = 4096

        /** 出错时的回应只用来诊断，服务器返回一整个文件也不全读。 */
        const val MAX_ERROR_BODY_BYTES = 64 * 1024
    }
}

/** [host] 是不是这台设备自己。域名也可能指向本机，所以要解析出来再看；写法再怪的 IP 也一样。 */
internal fun pointsToThisDevice(host: String, lookup: (String) -> List<InetAddress>): Boolean =
    lookup(host.removeSurrounding("[", "]")).any { it.isLoopbackAddress || it.isAnyLocalAddress }
