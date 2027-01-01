package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.BrokenAnswers
import io.github.gladtbam.koi.core.testing.checkMangled
import java.nio.ByteBuffer
import java.nio.ByteOrder
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test

class EmbyBrokenAnswersTest {
    private val session = Session(
        server = ServerInfo("bef2", "Emby", "4.10.3.0", ServerType.EMBY, "https://nas/emby"),
        userId = "u1",
        userName = "koi",
        accessToken = "t",
    )

    @Volatile
    private var answer = ByteArray(0)

    private val http = EmbyHttp(
        OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(answer.toResponseBody())
                .build()
        }.build(),
        EmbyClientInfo("Koi", "1", "dev") { "TV" },
    )

    @Test(timeout = 120_000)
    fun `服务器返回的内容坏了时当作读取失败`() {
        BrokenAnswers(session, EmbyLibraryService(http), EmbyPlaybackService(http)).check { answer = it }
    }

    @Test(timeout = 60_000)
    fun `服务器推送的消息坏了时不理`() {
        val messages = listOf(
            """{"MessageType":"Play","Data":{"ItemIds":["1","2"],"StartIndex":1,"StartPositionTicks":600000000,""" +
                """"PlayCommand":"PlayNow","AudioStreamIndex":1}}""",
            """{"MessageType":"Playstate","Data":{"Command":"Seek","SeekPositionTicks":"600000000"}}""",
            """{"MessageType":"GeneralCommand","Data":{"Name":"DisplayMessage","ControllingUserId":"u1",""" +
                """"Arguments":{"Header":"a","Text":"b","TimeoutMs":"5000"}}}""",
            """{"MessageType":"LibraryChanged","Data":{"ItemsAdded":["1"],"ItemsUpdated":["2"],"ItemsRemoved":[],""" +
                """"CollectionFolders":["3"]}}""",
            """{"MessageType":"ForceKeepAlive","Data":60}""",
        )
        checkMangled(messages.map { it.toByteArray() }) { parseEmbySocketMessage(String(it), "u1") }
        parseEmbySocketMessage("[".repeat(200_000), "u1")
        parseEmbySocketMessage("""{"Data":""".repeat(100_000), "u1")
    }

    @Test(timeout = 60_000)
    fun `缩略图文件坏了时当作没有`() {
        val images = listOf(ByteArray(30), ByteArray(20), ByteArray(10))
        val bytes = ByteBuffer.allocate(64 + 4 * 8 + 60).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put(byteArrayOf(0x89.toByte(), 0x42, 0x49, 0x46, 0x0D, 0x0A, 0x1A, 0x0A))
            .putInt(0)
            .putInt(images.size)
            .putInt(10_000)
            .position(64)
        var offset = 64 + 4 * 8
        images.forEachIndexed { index, image ->
            bytes.putInt(index).putInt(offset)
            offset += image.size
        }
        bytes.putInt(-1).putInt(offset)
        checkMangled(listOf(bytes.array()), rounds = 20_000) { data ->
            val file = BifFile.parse(data) ?: return@checkMangled
            for (index in -1..minOf(file.count, 100)) file.image(index)
        }
    }
}
