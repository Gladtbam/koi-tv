package io.github.gladtbam.koi.core.data.dlna

import android.util.Log
import io.github.gladtbam.koi.core.data.lan.LanServer
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * 投屏用的 HTTP 服务：设备和服务的说明、手机的调用（SOAP）、事件订阅（GENA）。
 *
 * 不接在 [LanServer] 上：那个是给浏览器看的网页，收文件、按语言出页面、一个连接一个线程；
 * 手机投屏时每秒来问一次位置，这里的线程要能重复用，还要知道对方是谁。读请求头用的是同一份代码。
 */
internal class DlnaHttpServer(
    private val device: RendererDevice,
    private val control: RendererControl,
    private val subscriptions: EventSubscriptions,
    private val preferredPort: Int = PREFERRED_PORT,
) {
    @Volatile
    private var serverSocket: ServerSocket? = null
    private var workers: ThreadPoolExecutor? = null
    private val openSockets: MutableSet<Socket> = ConcurrentHashMap.newKeySet()

    /** 正在用的端口；没启动时为 null。 */
    val port: Int? get() = serverSocket?.localPort

    @Throws(IOException::class)
    @Synchronized
    fun start() {
        if (serverSocket != null) return
        // 端口尽量不变：有的手机应用记着上次的地址
        val socket = try {
            ServerSocket(preferredPort)
        } catch (_: IOException) {
            ServerSocket(0)
        }
        // 不排队，线程都在忙就回应忙；闲下来的线程一会儿后退出
        val pool = ThreadPoolExecutor(0, MAX_CONNECTIONS, IDLE_THREAD_SECONDS, TimeUnit.SECONDS, SynchronousQueue()) { task ->
            Thread(task, "Koi:Dlna-conn").apply { isDaemon = true }
        }
        serverSocket = socket
        workers = pool
        Thread({ acceptLoop(socket, pool) }, "Koi:Dlna-http").apply { isDaemon = true }.start()
    }

    @Synchronized
    fun stop() {
        closeQuietly(serverSocket ?: return)
        serverSocket = null
        workers?.shutdown()
        workers = null
        openSockets.forEach(::closeQuietly)
    }

    private fun acceptLoop(server: ServerSocket, pool: ThreadPoolExecutor) {
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (e: IOException) {
                if (server.isClosed) return
                // 比如一时打开的文件太多。歇一下再接，免得一直出错时空转
                Log.w(TAG, "接收连接出错", e)
                try {
                    Thread.sleep(ACCEPT_RETRY_MS)
                } catch (_: InterruptedException) {
                    return
                }
                continue
            }
            if (!LanAddress.isPrivate(socket.inetAddress)) {
                closeQuietly(socket)
                continue
            }
            try {
                pool.execute { serve(socket) }
            } catch (_: RejectedExecutionException) {
                try {
                    socket.use { Response(503).writeTo(it.getOutputStream()) }
                } catch (_: IOException) {
                }
            }
        }
    }

    private fun closeQuietly(closeable: AutoCloseable) {
        try {
            closeable.close()
        } catch (_: IOException) {
        }
    }

    private fun serve(socket: Socket) {
        openSockets += socket
        try {
            var afterResponse: (() -> Unit)? = null
            socket.use {
                it.soTimeout = SOCKET_TIMEOUT_MS
                // 登记之后再看一眼：刚好在登记前停下的话，那边没关到这个连接
                if (serverSocket == null) return
                val output = BufferedOutputStream(it.getOutputStream())
                val response = handle(it.inetAddress, BufferedInputStream(it.getInputStream()))
                response.writeTo(output)
                afterResponse = response.afterwards
            }
            afterResponse?.invoke()
        } catch (_: IOException) {
            // 手机断开了
        } catch (e: RuntimeException) {
            // 局域网里谁都能发请求，请求再怪也不能让 Koi 崩溃。异常信息里可能有地址，只记类型
            Log.w(TAG, "处理请求出错：${e.javaClass.simpleName}")
        } catch (_: OutOfMemoryError) {
            Log.w(TAG, "处理请求时内存不够")
        } finally {
            openSockets -= socket
        }
    }

    /** 回应。[afterwards] 在回应发完、连接断开后执行。 */
    internal class Response(
        val status: Int,
        val body: String = "",
        val headers: Map<String, String> = emptyMap(),
        private val withBody: Boolean = true,
        val afterwards: (() -> Unit)? = null,
    ) {
        fun writeTo(output: OutputStream) {
            val bytes = body.toByteArray()
            val head = buildString {
                append("HTTP/1.1 ").append(status).append(' ').append(STATUS_TEXT[status] ?: "OK").append("\r\n")
                if (bytes.isNotEmpty()) append("CONTENT-TYPE: text/xml; charset=\"utf-8\"\r\n")
                append("CONTENT-LENGTH: ").append(bytes.size).append("\r\n")
                headers.forEach { (name, value) -> append(name).append(": ").append(value).append("\r\n") }
                append("CONNECTION: close\r\n\r\n")
            }
            output.write(head.toByteArray(Charsets.ISO_8859_1))
            if (withBody) output.write(bytes)
            output.flush()
        }
    }

    /** 处理 [peer] 的一个请求，测试也用它。 */
    internal fun handle(peer: InetAddress, input: InputStream): Response {
        val request = LanServer.readRequest(input) ?: return Response(400)
        // 只有浏览器才带 Origin，投屏应用不带：别的网站不能让用户的浏览器往电视上投东西。
        // 用域名打开的也不理，别的网站可以把自己的域名指到电视的地址
        if (request.headers["origin"] != null) return Response(403)
        request.headers["host"]?.let { if (it.isNotEmpty() && !LanServer.isIpHost(it)) return Response(403) }
        return when (request.method.uppercase()) {
            "GET" -> describe(request.path)
            "HEAD" -> describe(request.path, withBody = false)
            "POST" -> {
                val service = UpnpService.entries.firstOrNull { it.controlPath == request.path } ?: return Response(404)
                control(service, request, input)
            }
            "SUBSCRIBE" -> eventService(request)?.let { subscribe(it, request, peer) } ?: Response(404)
            "UNSUBSCRIBE" -> eventService(request)?.let { unsubscribe(it, request, peer) } ?: Response(404)
            else -> Response(405)
        }
    }

    private fun describe(path: String, withBody: Boolean = true): Response {
        val document = if (path == RendererDevice.DESCRIPTION_PATH) {
            device.description()
        } else {
            UpnpService.entries.firstOrNull { it.descriptionPath == path }?.description() ?: return Response(404)
        }
        return Response(200, document, serverHeader, withBody)
    }

    private fun control(service: UpnpService, request: LanServer.Request, input: InputStream): Response {
        val length = request.headers["content-length"]?.toLongOrNull() ?: return Response(411)
        if (length !in 0..MAX_BODY_BYTES) return Response(413)
        val body = readBody(input, length.toInt()) ?: return Response(400)
        return try {
            val call = Soap.parse(String(body, Charsets.UTF_8)) ?: return Response(400)
            val action = service.action(call.action) ?: throw UpnpException(UpnpException.INVALID_ACTION)
            Response(200, Soap.response(service, action, control.perform(service, action, call)), controlHeaders)
        } catch (e: UpnpException) {
            Response(500, Soap.fault(e), controlHeaders)
        }
    }

    /** 收全 [length] 字节；断开了，或者一直慢慢地发时返回 null。 */
    private fun readBody(input: InputStream, length: Int): ByteArray? {
        val deadline = System.nanoTime() + BODY_NANOS
        val body = ByteArray(length)
        var filled = 0
        while (filled < length) {
            val read = input.read(body, filled, length - filled)
            if (read < 0 || System.nanoTime() > deadline) return null
            filled += read
        }
        return body
    }

    private fun eventService(request: LanServer.Request): UpnpService? = UpnpService.entries.firstOrNull { it.eventPath == request.path }

    private fun subscribe(service: UpnpService, request: LanServer.Request, peer: InetAddress): Response {
        val timeout = EventSubscriptions.timeoutSeconds(request.headers["timeout"])
        val callbackHeader = request.headers["callback"]
        val existing = request.headers["sid"]
        if (existing != null) {
            if (callbackHeader != null || request.headers["nt"] != null) return Response(400)
            if (!subscriptions.renew(service, existing, peer, timeout)) return Response(412)
            return Response(200, headers = subscribed(existing, timeout))
        }
        if (!request.headers["nt"].equals("upnp:event", ignoreCase = true)) return Response(412)
        val callback = callbackHeader?.let { EventCallback.parse(it, peer) } ?: return Response(412)
        val subscription = subscriptions.subscribe(service, callback, timeout) ?: return Response(503)
        return Response(
            200,
            headers = subscribed(subscription.id, timeout),
            afterwards = { subscriptions.sendInitial(subscription) { control.events(service) } },
        )
    }

    private fun unsubscribe(service: UpnpService, request: LanServer.Request, peer: InetAddress): Response {
        val id = request.headers["sid"] ?: return Response(412)
        return Response(if (subscriptions.unsubscribe(service, id, peer)) 200 else 412)
    }

    private fun subscribed(id: String, timeout: Int) = serverHeader + mapOf("SID" to id, "TIMEOUT" to "Second-$timeout")

    private val serverHeader = mapOf("SERVER" to device.product)
    private val controlHeaders = serverHeader + ("EXT" to "")

    private companion object {
        const val TAG = "DlnaHttpServer"

        /** UPnP 建议用 49152 以上的端口。 */
        private const val PREFERRED_PORT = 49_790
        const val MAX_CONNECTIONS = 6
        const val IDLE_THREAD_SECONDS = 15L
        const val SOCKET_TIMEOUT_MS = 10_000
        const val ACCEPT_RETRY_MS = 200L
        const val BODY_NANOS = 15_000_000_000L

        /** 地址和 DIDL-Lite 一般几 KB，转义后会变长。 */
        const val MAX_BODY_BYTES = 128L * 1024

        val STATUS_TEXT = mapOf(
            200 to "OK", 400 to "Bad Request", 403 to "Forbidden", 404 to "Not Found", 405 to "Method Not Allowed",
            411 to "Length Required", 412 to "Precondition Failed", 413 to "Payload Too Large",
            500 to "Internal Server Error", 503 to "Service Unavailable",
        )
    }
}
