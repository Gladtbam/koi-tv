package io.github.gladtbam.koi

import android.util.Base64
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.concurrent.thread

/**
 * 测试用的假服务器：按 Emby 的接口回答，只有一个账号、一个电影库、一部片，还有一部两集的剧，不在任何一个库里。
 * 没写到的接口回答“什么也没有”。
 *
 * 片和剧集播的都是 [assets] 里的 film.mkv：60 秒纯绿色画面，内封一条整屏居中的洋红色 ASS 字幕，用 FFmpeg 生成。
 * 字幕一直是同样的字，但每 2 秒一句，和关键帧对齐：MKV 里每句只存在开始的地方，整片只有一句的话，
 * 从中间接着播时不一定读得到它，机器慢的时候测试就会失败。
 * 要它转码时给的是 film.m3u8 和 film.ts（同样的画面，每秒 6 帧，文件小一些），字幕单独取，是 film.ass。
 */
internal class FakeEmbyServer(private val assets: (name: String) -> ByteArray) {

    /** 手机投屏时用局域网里的地址来取片，所以不能只听 127.0.0.1。 */
    private val sockets = listOf(PORT, SECOND_PORT).map { ServerSocket(it, BACKLOG) }
    private val film by lazy { assets("film.mkv") }

    /** 收到的请求，“方法 路径”，不带参数。 */
    val requests = CopyOnWriteArrayList<String>()

    /** 每次读影片从文件的哪里读起。 */
    val streamStarts = CopyOnWriteArrayList<Long>()

    /** 收到的开始和停止播放的报告，按先后：“开始 条目”“停止 条目”。 */
    val reports = CopyOnWriteArrayList<String>()

    /** [reports] 里的每一次播到了哪里。 */
    val reportedMillis = CopyOnWriteArrayList<Long>()

    /** [reports] 里的每一次是不是暂停着。 */
    val reportedPaused = CopyOnWriteArrayList<Boolean>()

    /** 报告停止的那几次播放的 PlaySessionId：真的服务器照着它停掉转码。 */
    val endedSessions = CopyOnWriteArrayList<String>()

    /** 播放器最近一次说自己是不是暂停着，包括播放中的进度报告；还没说过时为 null。 */
    @Volatile
    var paused: Boolean? = null

    /** 影片每秒只给 256 字节，别的照常：像媒体放在很慢的硬盘或者网盘上。 */
    @Volatile
    var slowFiles = false

    /** 接受推送消息用的 WebSocket，平时没有。 */
    @Volatile
    var pushes = false
    private val pushing = CopyOnWriteArrayList<Socket>()
    val isPushing: Boolean get() = pushing.isNotEmpty()

    @Volatile
    private var down = false

    /** 第一个地址断了：连上马上断开，正在传的也断开。第二个照常。 */
    @Volatile
    private var firstLost = false
    private val firstConnections = CopyOnWriteArraySet<Socket>()

    /** 收到的请求里，发到第二个地址的。 */
    val secondRequests = CopyOnWriteArrayList<String>()

    /** 这些路径现在回答 404。 */
    val missing = CopyOnWriteArraySet<String>()

    init {
        for (socket in sockets) thread(isDaemon = true, name = "fake-server") { serve(socket) }
        thread(isDaemon = true, name = "fake-server-discovery", block = ::answerDiscovery)
    }

    /** 像真的服务器那样停下：先发 [message] 给连着的客户端再断开，之后像正在停下的 Emby 那样回答 500，直到 [comeBack]。 */
    fun goDown(message: String) {
        down = true
        for (connection in pushing) {
            val text = """{"MessageType":"$message","Data":""}""".encodeToByteArray()
            // 不分段的文字，短的长度只占一个字节
            connection.getOutputStream().write(byteArrayOf(TEXT_FRAME, text.size.toByte()) + text)
            connection.close()
        }
        pushing.clear()
    }

    private fun serve(socket: ServerSocket) {
        while (true) {
            val connection = socket.accept()
            val first = connection.localPort == PORT
            thread(isDaemon = true, name = "fake-server-request") {
                try {
                    if (first) firstConnections += connection
                    connection.use { if (!first || !firstLost) answer(it) }
                } catch (_: IOException) {
                    // 播放器换位置、退出播放时会断开
                } finally {
                    firstConnections -= connection
                }
            }
        }
    }

    /** 第一个地址断了，直到 [comeBack]。 */
    fun loseFirstAddress() {
        firstLost = true
        firstConnections.forEach { it.close() }
    }

    fun comeBack() {
        firstLost = false
        down = false
    }

    /** 局域网里找服务器时回应。平时不回应：Koi 会问要不要添加这个地址。 */
    @Volatile
    var isDiscoverable = false

    /** 局域网里找服务器时，报出 [OTHER_ADDRESS]：和登录时填的不是同一个地址。 */
    private fun answerDiscovery() {
        val answer = """{"Address":"$OTHER_ADDRESS","Id":"koi-test","Name":"$SERVER"}""".encodeToByteArray()
        DatagramSocket(DISCOVERY_PORT).use { socket ->
            val question = DatagramPacket(ByteArray(64), 64)
            while (true) {
                socket.receive(question)
                if (isDiscoverable) socket.send(DatagramPacket(answer, answer.size, question.socketAddress))
            }
        }
    }

    private fun answer(connection: Socket) {
        val input = BufferedInputStream(connection.getInputStream())
        val (method, target) = input.line().split(' ').also { if (it.size < 2) return }
        val headers = generateSequence { input.line().takeIf { it.isNotEmpty() } }
            .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        val body = input.readNBytesCompat(headers["content-length"]?.toInt() ?: 0).decodeToString()
        // 只去掉整个一段：地址里没写 /emby 时，/embywebsocket 不能只剩后一半
        val path = target.substringBefore('?').let { if (it.startsWith("/emby/")) it.removePrefix("/emby") else it }
        requests += "$method $path"
        if (connection.localPort == SECOND_PORT) secondRequests += "$method $path"

        val output = connection.getOutputStream()
        when {
            down -> output.send(500, "")
            path in missing -> output.send(404, "")
            path.startsWith("/Videos/") && path.endsWith("/stream") -> {
                val range = headers["range"]
                streamStarts += range?.substringAfter("bytes=")?.substringBefore('-')?.toLongOrNull() ?: 0
                output.send(film, "video/x-matroska", range, mayBeSlow = true)
            }
            path == "/Playback/BitrateTest" -> output.send(ByteArray(SPEED_TEST_SIZE), "application/octet-stream", null)
            path == TRANSCODE_PATH -> output.send(assets("film.m3u8"), "application/vnd.apple.mpegurl", range = null)
            path == "/videos/$EPISODE_1/film.ts" -> output.send(assets("film.ts"), "video/mp2t", headers["range"])
            path == "/Videos/$EPISODE_1/$EPISODE_1/Subtitles/2/Stream.ass" ->
                output.send(assets("film.ass"), "text/x-ssa", range = null)
            path == "/Users/AuthenticateByName" ->
                if ("\"$PASSWORD\"" in body) output.send(200, SIGNED_IN) else output.send(401, "")
            path.startsWith("/Sessions/") -> {
                val item = ITEM_ID.find(body)?.groupValues?.get(1)
                val report = when (path) {
                    "/Sessions/Playing" -> "开始 $item"
                    "/Sessions/Playing/Stopped" -> "停止 $item"
                    else -> null
                }
                val isPaused = "\"IsPaused\":true" in body
                // 登记设备能力也在 /Sessions/ 下面
                when (path) {
                    "/Sessions/Playing", "/Sessions/Playing/Progress" -> paused = isPaused
                    "/Sessions/Playing/Stopped" -> PLAY_SESSION.find(body)?.let { endedSessions += it.groupValues[1] }
                }
                if (report != null) {
                    reportedMillis += POSITION.find(body)?.run { groupValues[1].toLong() / TICKS_PER_MILLI } ?: 0
                    reportedPaused += isPaused
                    reports += report
                }
                output.send(204, "")
            }
            path.startsWith("/embywebsocket") -> {
                val key = headers["sec-websocket-key"]
                if (!pushes || key == null) return output.send(404, "")
                output.write(
                    (
                        "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                            "Sec-WebSocket-Accept: ${accept(key)}\r\n\r\n"
                        ).encodeToByteArray(),
                )
                pushing += connection
                try {
                    // 客户端发来的不看，等它断开
                    while (input.read() >= 0) Unit
                } finally {
                    pushing -= connection
                }
            }
            else -> output.send(200, json(path))
        }
    }

    private fun accept(key: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest("$key$WEB_SOCKET_ID".encodeToByteArray())
        return Base64.encodeToString(digest, Base64.NO_WRAP)
    }

    private fun json(path: String): String = when (path) {
        "/System/Info/Public" -> """{"Id":"koi-test","ServerName":"$SERVER","Version":"4.9.1.0"}"""
        "/Users/$USER" -> """{"Id":"$USER","Name":"$USER","Policy":{}}"""
        "/Users/$USER/Views" -> list("""{"Id":"films","Name":"$LIBRARY","CollectionType":"movies"}""")
        "/Users/$USER/Items/Latest" -> "[$FILM_ITEM]"
        "/Users/$USER/Items/$FILM" -> FILM_ITEM
        "/Users/$USER/Items/$EPISODE_1" -> episode(EPISODE_1, 1)
        "/Users/$USER/Items/$EPISODE_2" -> episode(EPISODE_2, 2)
        "/Shows/$SERIES/Episodes" -> list(episode(EPISODE_1, 1), episode(EPISODE_2, 2))
        "/Items/$FILM/PlaybackInfo" -> """{"MediaSources":[${source(FILM)}],"PlaySessionId":"play-1"}"""
        "/Items/$EPISODE_1/PlaybackInfo" ->
            """{"MediaSources":[${source(EPISODE_1, transcoded = true)}],"PlaySessionId":"$TRANSCODE_SESSION"}"""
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

    private fun OutputStream.send(file: ByteArray, type: String, range: String?, mayBeSlow: Boolean = false) {
        val start = range?.substringAfter("bytes=")?.substringBefore('-')?.toIntOrNull() ?: 0
        val end = range?.substringAfter('-')?.toIntOrNull()?.coerceAtMost(file.lastIndex) ?: file.lastIndex
        if (start > file.lastIndex) return send(416, "")
        val status = if (range == null) "200 OK" else "206 Partial Content"
        write(
            (
                "HTTP/1.1 $status\r\nContent-Type: $type\r\nAccept-Ranges: bytes\r\n" +
                    "Content-Length: ${end - start + 1}\r\nContent-Range: bytes $start-$end/${file.size}\r\n$CLOSE"
                ).encodeToByteArray(),
        )
        var from = start
        while (from <= end) {
            // 不再慢了的话，剩下的一下子给完
            val slow = mayBeSlow && slowFiles
            val count = if (slow) minOf(SLOW_CHUNK, end - from + 1) else end - from + 1
            write(file, from, count)
            flush()
            from += count
            if (slow) Thread.sleep(SLOW_INTERVAL_MS)
        }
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
        const val PORT = 18_096
        private const val SECOND_PORT = 18_097
        private const val DISCOVERY_PORT = 7359
        private const val BACKLOG = 50
        private const val SPEED_TEST_SIZE = 4 * 1024 * 1024
        private const val SLOW_CHUNK = 64
        private const val SLOW_INTERVAL_MS = 250L
        private const val TEXT_FRAME = 0x81.toByte()
        private const val WEB_SOCKET_ID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        private const val CLOSE = "Connection: close\r\n\r\n"

        const val ADDRESS = "http://127.0.0.1:$PORT"
        const val OTHER_ADDRESS = "http://localhost:$PORT"
        const val SECOND_ADDRESS = "http://127.0.0.1:$SECOND_PORT"
        const val SERVER = "Koi test server"
        const val USER = "tester"
        const val PASSWORD = "test-password"
        const val LIBRARY = "Films"
        const val FILM = "film-1"
        const val FILM_NAME = "Green Film"
        const val EPISODE_1 = "episode-1"
        const val EPISODE_2 = "episode-2"
        private const val SERIES = "series-1"

        /** 转码时播放列表的路径，真的服务器在后面还带着一串参数。 */
        const val TRANSCODE_PATH = "/videos/$EPISODE_1/master.m3u8"
        const val TRANSCODE_SESSION = "transcode-1"

        private val POSITION = Regex(""""PositionTicks":(\d+)""")
        private val PLAY_SESSION = Regex(""""PlaySessionId":"([^"]+)""")
        private const val TICKS_PER_MILLI = 10_000
        private val ITEM_ID = Regex(""""ItemId":"([^"]*)"""")

        /** 分辨率和码率比真的文件写得高，播放时才有更低的画质可选。 */
        private fun source(id: String, transcoded: Boolean = false) = """{"Id":"$id","Type":"Default","Name":"film",
            "Container":"mkv",${if (transcoded) TRANSCODED else ""}
            "Size":76120,"Bitrate":20000000,"DefaultAudioStreamIndex":1,"DefaultSubtitleStreamIndex":2,"MediaStreams":[
            {"Index":0,"Type":"Video","Codec":"h264","Profile":"Main","Width":1920,"Height":1080,"BitDepth":8,
            "RealFrameRate":24,"VideoRange":"SDR","IsDefault":true},
            {"Index":1,"Type":"Audio","Codec":"aac","Language":"eng","Channels":2,"IsDefault":true},
            {"Index":2,"Type":"Subtitle","Codec":"ass","Language":"chi","IsDefault":true}]}"""

        private const val TRANSCODED = """"TranscodingUrl":
            "$TRANSCODE_PATH?PlaySessionId=$TRANSCODE_SESSION&TranscodeReasons=ContainerBitrateExceedsLimit","""

        private val FILM_ITEM = """{"Id":"$FILM","Name":"$FILM_NAME","Type":"Movie","ProductionYear":2026,
            "RunTimeTicks":600000000,"Overview":"A film made for tests.","UserData":{},"MediaSources":[${source(FILM)}]}"""

        private fun episode(id: String, number: Int) = """{"Id":"$id","Name":"Part $number","Type":"Episode",
            "SeriesId":"$SERIES","SeriesName":"Green Series","SeasonId":"season-1","ParentIndexNumber":1,
            "IndexNumber":$number,"LocationType":"FileSystem","RunTimeTicks":600000000,"UserData":{},
            "MediaSources":[${source(id)}]}"""

        private const val SIGNED_IN =
            """{"User":{"Id":"$USER","Name":"$USER"},"AccessToken":"test-token","ServerId":"koi-test"}"""
    }
}
