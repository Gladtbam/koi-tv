package io.github.gladtbam.koi.core.data.lan

import android.util.Log
import io.github.gladtbam.koi.core.data.copyAtMost
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import okhttp3.MultipartReader
import okio.buffer
import okio.source

/**
 * 在局域网里开一个小网页，手机或电脑用浏览器打开 [urls] 里的地址，和电视互传文件。
 *
 * 电视上大多没有文件选择器，也读不了 U 盘，所以用这种办法。只在电视上对应的页面显示时开着，
 * 只做那个页面的事，所以地址就是 IP 和端口，手机上好输入。
 *
 * @param name 线程名，也用在日志里。
 * @param tempDir 收到的文件先放在这里，处理完就删；不收文件的网页没有。
 * @param freeBytes 还能写多少字节。
 * @param maxConnections 同时处理几个连接，多出来的回应忙。
 */
abstract class LanServer internal constructor(
    private val name: String,
    private val tempDir: File? = null,
    private val freeBytes: (File) -> Long = File::getUsableSpace,
    maxConnections: Int = MAX_CONNECTIONS,
) {

    @Volatile
    private var serverSocket: ServerSocket? = null
    private val connections = Semaphore(maxConnections)

    /** 正在处理的连接。 */
    private val openSockets: MutableSet<Socket> = ConcurrentHashMap.newKeySet()

    /** 正在用的端口；没启动时为 null。 */
    internal val port: Int? get() = serverSocket?.localPort

    /** 局域网里打开的地址，每个网络接口一个；没启动或没连上局域网时为空。 */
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
        // 上次收到一半应用就被关掉时留下的。这次运行里的不动：离开页面再打开时，上一次收完的可能还在导入
        if (tempDir != null && cleanedDirs.add(tempDir)) tempDir.listFiles()?.forEach { it.delete() }
        Thread({ acceptLoop(socket) }, name).apply { isDaemon = true }.start()
        Log.i(TAG, "$name 在端口 ${socket.localPort} 上启动")
    }

    @Synchronized
    fun stop() {
        val socket = serverSocket ?: return
        serverSocket = null
        closeQuietly(socket)
        // 还没收完的不再收，页面关了以后不能又导入什么；已经收完的照常回应，手机上看得到结果
        for (open in openSockets) {
            try {
                open.shutdownInput()
            } catch (_: IOException) {
            }
        }
        Log.i(TAG, "$name 停止")
    }

    private fun acceptLoop(server: ServerSocket) {
        server.acceptUntilClosed(TAG, ::isLanPeer) { socket ->
            if (!connections.tryAcquire()) {
                try {
                    socket.use { respond(it.getOutputStream(), 503, "text/plain", "busy".toByteArray()) }
                } catch (e: IOException) {
                    Log.w(TAG, "回应忙时出错", e)
                }
                return@acceptUntilClosed
            }
            Thread({
                try {
                    handle(socket, server)
                } finally {
                    connections.release()
                }
            }, "$name-conn").apply { isDaemon = true }.start()
        }
    }

    private fun handle(socket: Socket, server: ServerSocket) {
        openSockets += socket
        try {
            socket.use {
                it.soTimeout = SOCKET_TIMEOUT_MS
                val input = StoppableInputStream(it.getInputStream()) { serverSocket !== server }
                handle(BufferedInputStream(input), BufferedOutputStream(it.getOutputStream()))
            }
        } catch (e: IOException) {
            Log.w(TAG, "处理请求出错", e)
        } catch (e: RuntimeException) {
            // 局域网里谁都能发请求，请求再怪也不能让 Koi 崩溃
            Log.w(TAG, "处理请求出错", e)
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "处理请求时内存不够", e)
        } finally {
            openSockets -= socket
        }
    }

    /** 处理一个请求，测试也用它。 */
    internal fun handle(input: InputStream, output: OutputStream) {
        val request = readRequest(input) ?: return respond(output, 400, "text/plain", "bad request".toByteArray())
        // 电视上显示的都是 IP 地址。用域名打开的不理：别的网站可以把自己的域名指到这个地址，
        // 用户的浏览器就把它当成同一个网站，能读到页面内容，也能提交
        val host = request.headers["host"]
        if (host != null && !isIpHost(host)) {
            return respond(output, 403, "text/plain", "Open the IP address shown on the TV.".toByteArray())
        }
        // 只收这个网页自己的表单：别的网站也能让用户的浏览器往这里提交
        val origin = request.headers["origin"]
        if (request.method == "POST" && origin != null && origin.substringAfter("://") != host) {
            return respond(output, 403, "text/plain", "forbidden".toByteArray())
        }
        val lang = PageLanguage.fromAcceptLanguage(request.headers["accept-language"])
        val length = request.headers["content-length"]?.toLongOrNull() ?: 0
        val body = LimitedInputStream(input, length)
        if (!answer(request, lang, body, output)) respond(output, 404, "text/plain", "not found".toByteArray())
        discard(body)
    }

    /**
     * 没收完就回应了（文件太大之类）时把剩下的读掉再断开：还有没读的数据就断开，系统会重置连接，
     * 浏览器可能只显示“连接已重置”，看不到原因。剩得太多时不等。
     */
    private fun discard(body: InputStream) {
        val deadline = System.nanoTime() + DISCARD_NANOS
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        try {
            var read = 0
            while (read >= 0 && System.nanoTime() < deadline) read = body.read(buffer)
        } catch (_: IOException) {
            // 对方已经断开，或者一直没再发
        }
    }

    /** 回应 [request]；没有这个地址时返回 false。请求的内容还没读，在 [input] 里。 */
    internal abstract fun answer(
        request: Request,
        lang: PageLanguage,
        input: InputStream,
        output: OutputStream,
    ): Boolean

    /**
     * 收表单上传的文件，最多 [MAX_PARTS] 个，每收完一个调一次 [onFile]（原来的文件名和临时文件，返回后临时文件就删掉）。
     * 全部收完返回 null，否则返回哪里不对；之前收完的几个已经交给 [onFile] 了。
     */
    internal fun receiveFiles(
        request: Request,
        input: InputStream,
        output: OutputStream,
        maxTotalBytes: Long,
        maxFileBytes: Long,
        onFile: (name: String, file: File) -> Unit,
    ): UploadProblem? {
        val tempDir = checkNotNull(tempDir)
        val length = request.headers["content-length"]?.toLongOrNull() ?: return UploadProblem.NO_LENGTH
        if (length > maxTotalBytes) return UploadProblem.TOO_LARGE
        val boundary =
            request.headers["content-type"]?.let(::multipartBoundary) ?: return UploadProblem.NOT_MULTIPART
        if (request.headers["expect"].equals("100-continue", ignoreCase = true)) {
            output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            output.flush()
        }
        try {
            val reader = MultipartReader(LimitedInputStream(input, length).source().buffer(), boundary)
            tempDir.mkdirs()
            var parts = 0
            while (true) {
                val part = reader.nextPart() ?: return null
                if (++parts > MAX_PARTS) return UploadProblem.TOO_MANY
                // 没有文件名的是普通表单字段，或者没选文件。没读的内容读下一部分时自动跳过
                val fileName = part.headers["Content-Disposition"]?.let(::uploadedFileName) ?: continue
                val temp = File.createTempFile("upload", ".tmp", tempDir)
                try {
                    val size = TempOutput(temp, reserve = minOf(MIN_FREE_BYTES, maxFileBytes)).use {
                        part.body.inputStream().copyAtMost(it, maxFileBytes + 1)
                    }
                    if (size > maxFileBytes) return UploadProblem.TOO_LARGE
                    onFile(fileName, temp)
                } finally {
                    temp.delete()
                }
            }
        } catch (e: NoSpaceException) {
            Log.w(TAG, "存储空间不够", e)
            return UploadProblem.NO_SPACE
        } catch (e: IOException) {
            Log.w(TAG, "上传中断", e)
            return UploadProblem.INTERRUPTED
        }
    }

    /**
     * 读普通表单（没有文件）的各个字段；格式不对、太长时返回 null。里面可能有密码，出错时不写日志，
     * 解码失败的异常信息里带着原文，也不往外抛。
     */
    internal fun receiveForm(request: Request, input: InputStream): Map<String, String>? {
        val length =
            request.headers["content-length"]?.toLongOrNull()?.takeIf { it in 0..MAX_FORM_BYTES } ?: return null
        val type = request.headers["content-type"].orEmpty().substringBefore(';').trim()
        if (!type.equals("application/x-www-form-urlencoded", ignoreCase = true)) return null
        val body = readBody(input, length.toInt()) ?: return null
        return try {
            String(body, Charsets.ISO_8859_1).split('&').filter { it.isNotEmpty() }.associate { field ->
                URLDecoder.decode(field.substringBefore('='), "UTF-8") to URLDecoder.decode(
                    field.substringAfter('=', ""),
                    "UTF-8",
                )
            }
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    internal class Request(val method: String, val path: String, val headers: Map<String, String>)

    internal fun respondHtml(output: OutputStream, status: Int, html: String) =
        respond(output, status, "text/html; charset=utf-8", html.toByteArray(Charsets.UTF_8))

    /** [headers] 是另外要加的回应头。 */
    internal fun respond(
        output: OutputStream,
        status: Int,
        contentType: String,
        body: ByteArray,
        headers: Map<String, String> = emptyMap(),
    ) {
        respondHead(output, status, contentType, body.size.toLong(), headers)
        output.write(body)
        output.flush()
    }

    /** 回应 [file] 的内容，边读边发，不整个读进内存。 */
    internal fun respondFile(output: OutputStream, contentType: String, file: File) {
        file.inputStream().use { input ->
            respondHead(output, 200, contentType, file.length(), emptyMap())
            input.copyTo(output)
        }
        output.flush()
    }

    private fun respondHead(
        output: OutputStream,
        status: Int,
        contentType: String,
        length: Long,
        headers: Map<String, String>,
    ) {
        val reason = STATUS_TEXT[status] ?: "OK"
        val extra = headers.entries.joinToString("") { "${it.key}: ${it.value}\r\n" }
        val head = "HTTP/1.1 $status $reason\r\nContent-Type: $contentType\r\nContent-Length: $length\r\n" +
            "Cache-Control: no-store\r\n${extra}Connection: close\r\n\r\n"
        output.write(head.toByteArray(Charsets.ISO_8859_1))
    }

    /** 存储空间不够，和没收全分开：换一次网络再试也没用。 */
    private class NoSpaceException(cause: IOException? = null) : IOException("存储空间不够", cause)

    /** 写临时文件，快要把存储空间占满（剩下不到 [reserve] 字节）时停下。 */
    private inner class TempOutput(private val file: File, private val reserve: Long) : OutputStream() {
        private val output = file.outputStream()
        private var untilCheck = 0L

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (untilCheck <= 0) {
                if (freeBytes(file.parentFile!!) < reserve) throw NoSpaceException()
                untilCheck = SPACE_CHECK_BYTES
            }
            untilCheck -= len
            try {
                output.write(b, off, len)
            } catch (e: IOException) {
                throw NoSpaceException(e)
            }
        }

        override fun close() = output.close()
    }

    /** [stopped] 以后不再读：读到一半的也当作断开。 */
    private class StoppableInputStream(input: InputStream, private val stopped: () -> Boolean) :
        FilterInputStream(input) {
        override fun read(): Int = super.read().also { checkOpen() }

        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { checkOpen() }

        private fun checkOpen() {
            if (stopped()) throw IOException("页面已经关闭")
        }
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

    internal companion object {
        private const val TAG = "LanServer"

        /** 这次运行里清理过的临时目录。 */
        private val cleanedDirs: MutableSet<File> = ConcurrentHashMap.newKeySet()

        /** 好记一些的端口，被占用时随便用一个。 */
        const val PREFERRED_PORT = 8790
        const val MAX_CONNECTIONS = 4
        const val SOCKET_TIMEOUT_MS = 30_000
        const val MAX_REQUEST_HEADER_BYTES = 16 * 1024
        const val REQUEST_HEADER_NANOS = 15_000_000_000L
        const val BODY_NANOS = 15_000_000_000L
        const val DISCARD_NANOS = 20_000_000_000L
        const val MAX_FORM_BYTES = 16L * 1024
        const val MAX_PARTS = 500

        /** 收文件时至少给系统留这么多空间，每写 [SPACE_CHECK_BYTES] 看一次。 */
        const val MIN_FREE_BYTES = 50L * 1024 * 1024
        const val SPACE_CHECK_BYTES = 4L * 1024 * 1024

        val STATUS_TEXT = mapOf(
            200 to "OK",
            400 to "Bad Request",
            403 to "Forbidden",
            404 to "Not Found",
            411 to "Length Required",
            413 to "Payload Too Large",
            503 to "Service Unavailable",
            507 to "Insufficient Storage",
        )

        /** IPv4，或者方括号里的 IPv6；后面可以有端口。 */
        val IP_HOST = Regex("""(\d{1,3}(\.\d{1,3}){3}|\[[0-9a-fA-F:.]+])(:\d+)?""")

        fun isIpHost(host: String): Boolean = IP_HOST.matches(host)

        /** 请求行和请求头；格式不对或太长时返回 null。接收投屏的服务（dlna 包）也用它。 */
        fun readRequest(input: InputStream): Request? {
            val lines = mutableListOf<String>()
            var total = 0
            val line = ByteArrayOutputStream()
            // 一个字节一个字节慢慢发的连接会占着名额，别的手机就打不开页面了。从收到第一个字节算起：
            // 浏览器打开网页时会多连一个备用，用户选好文件、填好表单提交时才用它
            var startedAt = 0L
            while (true) {
                val byte = input.read()
                if (byte < 0) return null
                if (total == 0) {
                    startedAt = System.nanoTime()
                } else if (System.nanoTime() - startedAt > REQUEST_HEADER_NANOS) {
                    return null
                }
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
                if (colon <= 0) {
                    null
                } else {
                    header.substring(0, colon).trim().lowercase() to header.substring(colon + 1).trim()
                }
            }.toMap()
            return Request(parts[0], parts[1].substringBefore('?'), headers)
        }

        /**
         * 收全 [length] 字节；断开了，或者 [BODY_NANOS] 还没收完时返回 null：一直慢慢地发的连接会占着名额。
         * 只给很短的内容用。接收投屏的服务（dlna 包）也用它。
         */
        fun readBody(input: InputStream, length: Int, nanoTime: () -> Long = System::nanoTime): ByteArray? {
            val deadline = nanoTime() + BODY_NANOS
            val body = ByteArray(length)
            var filled = 0
            while (filled < length) {
                val read = input.read(body, filled, length - filled)
                if (read < 0 || nanoTime() > deadline) return null
                filled += read
            }
            return body
        }

        /**
         * 对方是不是在局域网里（或者 Tailscale 这类组网里）：私有的 IPv4 地址、运营商和组网用的 100.64.0.0/10、
         * IPv6 的链路本地地址和 fc00::/7。网页上给的只有 IPv4 地址，局域网里的手机不会用公网 IPv6 来连。
         */
        internal fun isLanPeer(address: InetAddress): Boolean {
            if (address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress) return true
            val bytes = address.address.map { it.toInt() and 0xFF }
            return if (bytes.size == 4) bytes[0] == 100 && bytes[1] in 64..127 else bytes[0] and 0xFE == 0xFC
        }

        /** 局域网的 IPv4 地址（10.x、172.16–31.x、192.168.x）。 */
        fun lanAddresses(): List<String> = try {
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
