package io.github.gladtbam.koi

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * 测试用的假服务器：按 Emby 的接口回答，只有一个账号、一个电影库、一部片。没写到的接口回答“什么也没有”。
 *
 * [film] 是 assets 里的 film.mkv：60 秒纯绿色画面，内封一条整屏居中的洋红色 ASS 字幕，用 FFmpeg 生成。
 */
internal class FakeEmbyServer(private val film: ByteArray) {

    // 安卓的 getLoopbackAddress 是 IPv6 的 ::1
    private val socket = ServerSocket(PORT, BACKLOG, InetAddress.getByName("127.0.0.1"))

    /** 收到的请求，“方法 路径”，不带参数。 */
    val requests = CopyOnWriteArrayList<String>()

    /** 收到的最后一次停止播放的内容。 */
    @Volatile
    var stopped: String? = null
        private set

    init {
        thread(isDaemon = true, name = "fake-server") {
            while (true) {
                val connection = socket.accept()
                thread(isDaemon = true, name = "fake-server-request") {
                    try {
                        connection.use(::answer)
                    } catch (_: IOException) {
                        // 播放器换位置、退出播放时会断开
                    }
                }
            }
        }
        thread(isDaemon = true, name = "fake-server-discovery", block = ::answerDiscovery)
    }

    /** 局域网里找服务器时，报出 [OTHER_ADDRESS]：和登录时填的不是同一个地址。 */
    private fun answerDiscovery() {
        val answer = """{"Address":"$OTHER_ADDRESS","Id":"koi-test","Name":"$SERVER"}""".encodeToByteArray()
        DatagramSocket(DISCOVERY_PORT).use { socket ->
            val question = DatagramPacket(ByteArray(64), 64)
            while (true) {
                socket.receive(question)
                socket.send(DatagramPacket(answer, answer.size, question.socketAddress))
            }
        }
    }

    private fun answer(connection: Socket) {
        val input = BufferedInputStream(connection.getInputStream())
        val (method, target) = input.line().split(' ').also { if (it.size < 2) return }
        val headers = generateSequence { input.line().takeIf { it.isNotEmpty() } }
            .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        val body = input.readNBytesCompat(headers["content-length"]?.toInt() ?: 0).decodeToString()
        val path = target.substringBefore('?').removePrefix("/emby")
        requests += "$method $path"

        val output = connection.getOutputStream()
        when {
            path == "/Videos/$FILM/stream" -> output.sendFilm(headers["range"])
            path == "/Users/AuthenticateByName" ->
                if ("\"$PASSWORD\"" in body) output.send(200, SIGNED_IN) else output.send(401, "")
            path == "/Sessions/Playing/Stopped" -> {
                stopped = body
                output.send(204, "")
            }
            path.startsWith("/Sessions/") -> output.send(204, "")
            // 没有推送消息用的 WebSocket
            path.startsWith("/embywebsocket") -> output.send(404, "")
            else -> output.send(200, json(path))
        }
    }

    private fun json(path: String): String = when (path) {
        "/System/Info/Public" -> """{"Id":"koi-test","ServerName":"$SERVER","Version":"4.9.1.0"}"""
        "/Users/$USER" -> """{"Id":"$USER","Name":"$USER","Policy":{}}"""
        "/Users/$USER/Views" -> list("""{"Id":"films","Name":"$LIBRARY","CollectionType":"movies"}""")
        "/Users/$USER/Items/Latest" -> "[$FILM_ITEM]"
        "/Users/$USER/Items/$FILM" -> FILM_ITEM
        "/Items/$FILM/PlaybackInfo" -> """{"MediaSources":[$FILM_SOURCE],"PlaySessionId":"play-1"}"""
        else -> list()
    }

    private fun list(vararg items: String) =
        """{"Items":[${items.joinToString(",")}],"TotalRecordCount":${items.size}}"""

    private fun OutputStream.send(status: Int, body: String) {
        val bytes = body.encodeToByteArray()
        write(
            "HTTP/1.1 $status OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\n".plus(CLOSE)
                .encodeToByteArray(),
        )
        write(bytes)
        flush()
    }

    private fun OutputStream.sendFilm(range: String?) {
        val start = range?.substringAfter("bytes=")?.substringBefore('-')?.toIntOrNull() ?: 0
        val end = range?.substringAfter('-')?.toIntOrNull()?.coerceAtMost(film.lastIndex) ?: film.lastIndex
        if (start > film.lastIndex) return send(416, "")
        val status = if (range == null) "200 OK" else "206 Partial Content"
        write(
            (
                "HTTP/1.1 $status\r\nContent-Type: video/x-matroska\r\nAccept-Ranges: bytes\r\n" +
                    "Content-Length: ${end - start + 1}\r\nContent-Range: bytes $start-$end/${film.size}\r\n$CLOSE"
                ).encodeToByteArray(),
        )
        write(film, start, end - start + 1)
        flush()
    }

    private fun InputStream.line(): String = buildString {
        while (true) {
            val next = read()
            if (next < 0 || next == '\n'.code) break
            if (next != '\r'.code) append(next.toChar())
        }
    }

    /** Android 13 才有 readNBytes。 */
    private fun InputStream.readNBytesCompat(count: Int): ByteArray {
        val bytes = ByteArray(count)
        var read = 0
        while (read < count) read += read(bytes, read, count - read).also { if (it < 0) return bytes }
        return bytes
    }

    companion object {
        /** 固定的：登录过一次以后，账号里存着这个地址。 */
        private const val PORT = 18_096
        private const val DISCOVERY_PORT = 7359
        private const val BACKLOG = 50
        private const val CLOSE = "Connection: close\r\n\r\n"

        const val ADDRESS = "http://127.0.0.1:$PORT"
        const val OTHER_ADDRESS = "http://localhost:$PORT"
        const val SERVER = "Koi test server"
        const val USER = "tester"
        const val PASSWORD = "test-password"
        const val LIBRARY = "Films"
        const val FILM = "film-1"
        const val FILM_NAME = "Green Film"

        /** 分辨率和码率比真的文件写得高，播放时才有更低的画质可选。 */
        private const val FILM_SOURCE = """{"Id":"$FILM","Type":"Default","Name":"film","Container":"mkv",
            "Size":76120,"Bitrate":20000000,"DefaultAudioStreamIndex":1,"DefaultSubtitleStreamIndex":2,"MediaStreams":[
            {"Index":0,"Type":"Video","Codec":"h264","Profile":"Main","Width":1920,"Height":1080,"BitDepth":8,
            "RealFrameRate":24,"VideoRange":"SDR","IsDefault":true},
            {"Index":1,"Type":"Audio","Codec":"aac","Language":"eng","Channels":2,"IsDefault":true},
            {"Index":2,"Type":"Subtitle","Codec":"ass","Language":"chi","IsDefault":true}]}"""

        private const val FILM_ITEM = """{"Id":"$FILM","Name":"$FILM_NAME","Type":"Movie","ProductionYear":2026,
            "RunTimeTicks":600000000,"Overview":"A film made for tests.","UserData":{},"MediaSources":[$FILM_SOURCE]}"""

        private const val SIGNED_IN =
            """{"User":{"Id":"$USER","Name":"$USER"},"AccessToken":"test-token","ServerId":"koi-test"}"""
    }
}
