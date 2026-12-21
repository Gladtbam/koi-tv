package io.github.gladtbam.koi.core.data.fonts

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.Semaphore
import javax.inject.Inject

/**
 * 在局域网里收字体。设置里的“导入字体”页显示时启动，离开时停止：手机或电脑在浏览器里打开 [urls] 里的地址，
 * 选字体文件或 zip 字体包上传，存进 [ImportedFonts]。
 *
 * 电视上大多没有文件选择器，Android 11 起也读不了 U 盘上的字体文件，所以用这种办法。
 * 只在页面显示时开着，只收字体，别的什么都不做，所以地址就是 IP 和端口，手机上好输入。
 */
class FontUploadServer internal constructor(
    private val fonts: ImportedFonts,
    private val tempDir: File,
) {

    @Inject
    constructor(fonts: ImportedFonts, @ApplicationContext context: Context) :
        this(fonts, File(context.cacheDir, "font-upload"))

    private val _reports = MutableSharedFlow<FontImportReport>(extraBufferCapacity = 8)

    /** 每次上传的结果。 */
    val reports: SharedFlow<FontImportReport> = _reports.asSharedFlow()

    @Volatile
    private var serverSocket: ServerSocket? = null
    private val connections = Semaphore(MAX_CONNECTIONS)

    /** 正在监听的端口；没启动时为 null。 */
    val port: Int? get() = serverSocket?.localPort

    /** 局域网里打开的地址，每个网络接口一个；没连上局域网时为空。 */
    fun urls(): List<String> {
        val port = port ?: return emptyList()
        return lanAddresses().map { "http://$it:$port" }
    }

    /** 启动；已经在运行时什么都不做。端口被占用时换一个。 */
    @Synchronized
    fun start() {
        if (serverSocket != null) return
        val socket = try {
            ServerSocket(PREFERRED_PORT)
        } catch (_: IOException) {
            ServerSocket(0)
        }
        serverSocket = socket
        Thread({ acceptLoop(socket) }, "Koi:FontUpload").apply { isDaemon = true }.start()
        Log.i(TAG, "开始在端口 ${socket.localPort} 接收字体")
    }

    @Synchronized
    fun stop() {
        val socket = serverSocket ?: return
        serverSocket = null
        try {
            socket.close()
        } catch (_: IOException) {
        }
        Log.i(TAG, "停止接收字体")
    }

    private fun acceptLoop(server: ServerSocket) {
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (_: SocketException) {
                return
            } catch (e: IOException) {
                Log.w(TAG, "接收连接出错", e)
                continue
            }
            if (!connections.tryAcquire()) {
                try {
                    socket.use { respond(it.getOutputStream(), 503, "text/plain", "busy".toByteArray()) }
                } catch (e: IOException) {
                    Log.w(TAG, "回应忙时出错", e)
                }
                continue
            }
            Thread({
                try {
                    handle(socket)
                } finally {
                    connections.release()
                }
            }, "Koi:FontUpload-conn").apply { isDaemon = true }.start()
        }
    }

    internal fun handle(socket: Socket) {
        try {
            socket.use {
                it.soTimeout = SOCKET_TIMEOUT_MS
                handle(BufferedInputStream(it.getInputStream()), BufferedOutputStream(it.getOutputStream()))
            }
        } catch (e: IOException) {
            Log.w(TAG, "处理请求出错", e)
        } catch (e: RuntimeException) {
            // 局域网里谁都能发请求，请求再怪也不能让 Koi 崩溃
            Log.w(TAG, "处理请求出错", e)
        }
    }

    /** 处理一个请求，测试也用它。 */
    internal fun handle(input: InputStream, output: OutputStream) {
        val request = readRequest(input) ?: return respond(output, 400, "text/plain", "bad request".toByteArray())
        val path = request.path
        val lang = PageLanguage.fromAcceptLanguage(request.headers["accept-language"])
        when {
            path == "/" && request.method == "GET" -> respondHtml(output, 200, FontUploadPage.form(lang, currentFonts()))
            path == "/upload" && request.method == "POST" -> upload(request, lang, input, output)
            else -> respond(output, 404, "text/plain", "not found".toByteArray())
        }
    }

    private fun currentFonts(): List<LocalFont> {
        fonts.fonts.value?.let { return it }
        fonts.refresh()
        return fonts.fonts.value.orEmpty()
    }

    private fun upload(request: Request, lang: PageLanguage, input: InputStream, output: OutputStream) {
        val length = request.headers["content-length"]?.toLongOrNull()
            ?: return respondHtml(output, 411, FontUploadPage.error(lang, lang.text.noContentLength))
        if (length > MAX_UPLOAD_BYTES) return respondHtml(output, 413, FontUploadPage.error(lang, lang.text.tooLarge))
        val boundary = request.headers["content-type"]?.let(MultipartReader::boundaryOf)
            ?: return respondHtml(output, 400, FontUploadPage.error(lang, lang.text.notMultipart))
        if (request.headers["expect"].equals("100-continue", ignoreCase = true)) {
            output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            output.flush()
        }
        var report = FontImportReport(emptyList(), emptyList())
        try {
            val reader = MultipartReader(LimitedInputStream(input, length), boundary)
            tempDir.mkdirs()
            while (true) {
                val headers = reader.nextPart() ?: break
                val fileName = headers["content-disposition"]?.let(MultipartReader::fileNameOf)
                if (fileName == null) {
                    // 普通表单字段
                    reader.copyBody(null, MAX_FIELD_BYTES)
                    continue
                }
                val temp = File.createTempFile("upload", ".tmp", tempDir)
                try {
                    temp.outputStream().use { reader.copyBody(it, MAX_FILE_BYTES) }
                    report += fonts.import(fileName, temp)
                } finally {
                    temp.delete()
                }
            }
        } catch (_: MultipartReader.TooLargeException) {
            if (report.imported.isNotEmpty()) _reports.tryEmit(report)
            return respondHtml(output, 413, FontUploadPage.error(lang, lang.text.tooLarge))
        } catch (e: IOException) {
            Log.w(TAG, "上传中断", e)
            if (report.imported.isNotEmpty()) _reports.tryEmit(report)
            return respondHtml(output, 400, FontUploadPage.error(lang, lang.text.interrupted))
        }
        _reports.tryEmit(report)
        respondHtml(output, 200, FontUploadPage.result(lang, report, currentFonts()))
    }

    internal class Request(val method: String, val path: String, val headers: Map<String, String>)

    /** 请求行和请求头；格式不对或太长时返回 null。 */
    private fun readRequest(input: InputStream): Request? {
        val lines = mutableListOf<String>()
        var total = 0
        val line = ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte < 0) return null
            total++
            if (total > MAX_REQUEST_HEADER_BYTES) return null
            if (byte == '\n'.code) {
                val text = line.toString(Charsets.ISO_8859_1.name()).removeSuffix("\r")
                line.reset()
                if (text.isEmpty()) break
                lines += text
            } else {
                line.write(byte)
            }
        }
        val parts = lines.firstOrNull()?.split(' ') ?: return null
        if (parts.size < 3) return null
        val headers = lines.drop(1).mapNotNull { header ->
            val colon = header.indexOf(':')
            if (colon <= 0) null else header.substring(0, colon).trim().lowercase() to header.substring(colon + 1).trim()
        }.toMap()
        return Request(parts[0], parts[1].substringBefore('?'), headers)
    }

    private fun respondHtml(output: OutputStream, status: Int, html: String) =
        respond(output, status, "text/html; charset=utf-8", html.toByteArray(Charsets.UTF_8))

    private fun respond(output: OutputStream, status: Int, contentType: String, body: ByteArray) {
        val reason = STATUS_TEXT[status] ?: "OK"
        val head = "HTTP/1.1 $status $reason\r\nContent-Type: $contentType\r\nContent-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
        output.write(head.toByteArray(Charsets.ISO_8859_1))
        output.write(body)
        output.flush()
    }

    /** 最多读 [remaining] 字节，之后当作结尾，不会读到下一个请求。 */
    private class LimitedInputStream(input: InputStream, private var remaining: Long) : FilterInputStream(input) {
        override fun read(): Int {
            if (remaining <= 0) return -1
            val byte = super.read()
            if (byte >= 0) remaining--
            return byte
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val read = super.read(b, off, minOf(len.toLong(), remaining).toInt())
            if (read > 0) remaining -= read
            return read
        }
    }

    companion object {
        private const val TAG = "FontUploadServer"

        /** 好记一些的端口，被占用时随便用一个。 */
        private const val PREFERRED_PORT = 8790
        private const val MAX_CONNECTIONS = 4
        private const val SOCKET_TIMEOUT_MS = 30_000
        private const val MAX_REQUEST_HEADER_BYTES = 16 * 1024
        private const val MAX_FIELD_BYTES = 64L * 1024

        /** 一次上传最多这么多；单个文件（主要是 zip 字体包）最多 [MAX_FILE_BYTES]。 */
        private const val MAX_UPLOAD_BYTES = 512L * 1024 * 1024
        private const val MAX_FILE_BYTES = 256L * 1024 * 1024

        private val STATUS_TEXT = mapOf(
            200 to "OK", 400 to "Bad Request", 404 to "Not Found", 411 to "Length Required",
            413 to "Payload Too Large", 503 to "Service Unavailable",
        )

        /** 局域网的 IPv4 地址（10.x、172.16–31.x、192.168.x）。 */
        private fun lanAddresses(): List<String> =
            try {
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.inetAddresses.toList() }
                    .filterIsInstance<Inet4Address>()
                    .filter { it.isSiteLocalAddress }
                    .mapNotNull { it.hostAddress }
                    .distinct()
            } catch (e: SocketException) {
                Log.w(TAG, "读不了网络地址", e)
                emptyList()
            }
    }
}
