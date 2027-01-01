package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.InterfaceCommand
import io.github.gladtbam.koi.core.model.OtherDevice
import io.github.gladtbam.koi.core.model.PlayMode
import io.github.gladtbam.koi.core.model.PlaystateAction
import io.github.gladtbam.koi.core.model.RemoteButton
import io.github.gladtbam.koi.core.model.RemoteCommand
import io.github.gladtbam.koi.core.model.ServerChange
import io.github.gladtbam.koi.core.model.ServerDown
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmbyRemoteControlTest {

    private val me = "9f0c"

    private fun parse(text: String) = parseEmbySocketMessage(text, userId = me)

    private fun command(text: String) = (parse(text) as EmbySocketMessage.Received).message

    @Test
    fun `播放指令`() {
        val text = """{"MessageType":"Play","Data":{"ItemIds":["101","102"],"StartPositionTicks":6000000000,""" +
            """"PlayCommand":"PlayNext","MediaSourceId":"mediasource_101","AudioStreamIndex":1,""" +
            """"SubtitleStreamIndex":"3","StartIndex":1}}"""

        assertEquals(
            RemoteCommand.Play(
                itemIds = listOf("101", "102"),
                startIndex = 1,
                startPositionMillis = 600_000,
                mediaSourceId = "mediasource_101",
                audioStreamIndex = 1,
                subtitleStreamIndex = 3,
                mode = PlayMode.NEXT,
            ),
            command(text),
        )
        assertNull(parse("""{"MessageType":"Play","Data":{"ItemIds":[]}}"""))
    }

    @Test
    fun `播放控制，包括 Emby 才有的相对跳转`() {
        assertEquals(
            RemoteCommand.Playstate(PlaystateAction.SEEK_RELATIVE, -100_000),
            command(
                """{"MessageType":"Playstate","Data":{"Command":"SeekRelative",""" +
                    """"SeekPositionTicks":-1000000000}}""",
            ),
        )
        assertEquals(
            RemoteCommand.Playstate(PlaystateAction.STOP),
            command("""{"MessageType":"Playstate","Data":{"Command":"Stop"}}"""),
        )
        assertNull(parse("""{"MessageType":"Playstate","Data":{"Command":"Shuffle"}}"""))
    }

    @Test
    fun `通用指令和心跳`() {
        assertEquals(
            RemoteCommand.SetSubtitleStream(-1),
            command(
                """{"MessageType":"GeneralCommand","Data":{"Name":"SetSubtitleStreamIndex",""" +
                    """"Arguments":{"Index":"-1"}}}""",
            ),
        )
        assertEquals(
            RemoteCommand.DisplayMessage(null, "开饭了", null),
            command("""{"MessageType":"GeneralCommand","Data":{"Name":"DisplayMessage","Arguments":{"Text":"开饭了"}}}"""),
        )
        assertEquals(
            InterfaceCommand.EnterText("异国日记"),
            command(
                """{"MessageType":"GeneralCommand","Data":{"Name":"SendString","ControllingUserId":"9F0C",""" +
                    """"Arguments":{"String":"异国日记"}}}""",
            ),
        )
        assertEquals(
            InterfaceCommand.Press(RemoteButton.BACK),
            command(
                """{"MessageType":"GeneralCommand","Data":{"Name":"Back","ControllingUserId":"9f0c","Arguments":{}}}""",
            ),
        )
        assertEquals(EmbySocketMessage.ForceKeepAlive(60), parse("""{"MessageType":"ForceKeepAlive","Data":60}"""))
        assertNull(parse("""{"MessageType":"SessionEnded","Data":{}}"""))
        assertNull(parse("不是 JSON"))
    }

    @Test
    fun `别的账号发来的、不知道是谁发来的按键都不接受`() {
        assertNull(
            parse(
                """{"MessageType":"GeneralCommand","Data":{"Name":"Select","ControllingUserId":"1a2b",""" +
                    """"Arguments":{}}}""",
            ),
        )
        assertNull(parse("""{"MessageType":"GeneralCommand","Data":{"Name":"Select","Arguments":{}}}"""))
    }

    @Test
    fun `内容变了的通知`() {
        assertEquals(
            ServerChange.UserDataChanged,
            command(
                """{"MessageType":"UserDataChanged","Data":{"UserId":"1","UserDataList":[{"ItemId":"101",""" +
                    """"Played":true}]}}""",
            ),
        )
        assertEquals(
            ServerChange.LibraryChanged(added = true, changedIds = setOf("102", "103"), libraryIds = setOf("4")),
            command(
                """{"MessageType":"LibraryChanged","Data":{"FoldersAddedTo":["9"],"ItemsAdded":["101"],""" +
                    """"ItemsUpdated":["102"],""" +
                    """"ItemsRemoved":["103"],"CollectionFolders":["4"],"IsEmpty":false}}""",
            ),
        )
        // 有的版本不写在哪个媒体库里
        assertEquals(
            ServerChange.LibraryChanged(added = false, changedIds = setOf("102"), libraryIds = emptySet()),
            command("""{"MessageType":"LibraryChanged","Data":{"ItemsUpdated":["102"]}}"""),
        )
    }

    @Test
    fun `服务器停下之前说要重启还是关闭`() {
        assertEquals(
            ServerChange.GoingDown(ServerDown.RESTARTING),
            command("""{"MessageType":"ServerRestarting","Data":""}"""),
        )
        assertEquals(ServerChange.GoingDown(ServerDown.STOPPED), command("""{"MessageType":"ServerShuttingDown"}"""))
    }

    @Test
    fun `让别的设备播放时，位置、版本和轨道都写在地址里，没选的不写`() {
        val urls = mutableListOf<HttpUrl>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            urls += chain.request().url
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(204)
                .message("")
                .body("".toResponseBody())
                .build()
        }.build()
        val http = EmbyHttp(client, EmbyClientInfo("Koi", "0.1.0", "dev1") { "TV" })
        val remote = EmbyRemoteControl(http) { emptyFlow() }
        val session =
            Session(ServerInfo("server", "家里", "4.10", ServerType.EMBY, "http://nas/emby"), me, "koi", "token")
        val play =
            RemoteCommand.Play(
                listOf("101", "102"),
                startPositionMillis = 754_000,
                mediaSourceId = "mediasource_101",
                subtitleStreamIndex = 3,
            )
        assertEquals(
            ServerResult.Success(Unit),
            runBlocking { remote.playOn(session, OtherDevice("a/b", "Chrome", null), play) },
        )
        val url = urls.single()
        assertEquals("/emby/Sessions/a%2Fb/Playing", url.encodedPath)
        val query = url.queryParameterNames.filter { !it.startsWith("X-Emby") }.associateWith { url.queryParameter(it) }
        assertEquals(
            mapOf(
                "PlayCommand" to "PlayNow",
                "ItemIds" to "101,102",
                "StartIndex" to "0",
                "StartPositionTicks" to "7540000000",
                "MediaSourceId" to "mediasource_101",
                "SubtitleStreamIndex" to "3",
            ),
            query,
        )
    }
}
