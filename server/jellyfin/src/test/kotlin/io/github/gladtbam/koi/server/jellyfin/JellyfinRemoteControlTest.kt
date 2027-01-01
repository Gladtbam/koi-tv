package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.InterfaceCommand
import io.github.gladtbam.koi.core.model.KnownServerRoutes
import io.github.gladtbam.koi.core.model.OtherDevice
import io.github.gladtbam.koi.core.model.PlayMode
import io.github.gladtbam.koi.core.model.PlaystateAction
import io.github.gladtbam.koi.core.model.RemoteButton
import io.github.gladtbam.koi.core.model.RemoteCommand
import io.github.gladtbam.koi.core.model.ServerChange
import io.github.gladtbam.koi.core.model.ServerDown
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.server.common.InterfaceCommands
import java.security.cert.X509Certificate
import java.util.UUID
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.model.api.GeneralCommand
import org.jellyfin.sdk.model.api.GeneralCommandType
import org.jellyfin.sdk.model.api.LibraryChangedMessage
import org.jellyfin.sdk.model.api.LibraryUpdateInfo
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlayRequest
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.PlaystateRequest
import org.jellyfin.sdk.model.api.UserDataChangedMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class JellyfinRemoteControlTest {

    private val a = UUID.fromString("7289ed1e-788a-ffa6-b5ed-5f4690d32ff4")
    private val b = UUID.fromString("125f5538-50d9-afe7-0e30-ec0ba924b74e")

    @Test
    fun `播放指令换成毫秒和服务器的条目 ID`() {
        val request = PlayRequest(
            itemIds = listOf(a, b),
            startPositionTicks = 6_000_000_000,
            playCommand = PlayCommand.PLAY_NOW,
            controllingUserId = UUID.randomUUID(),
            subtitleStreamIndex = 3,
            audioStreamIndex = 1,
            mediaSourceId = "src",
            startIndex = 1,
        )

        assertEquals(
            RemoteCommand.Play(
                itemIds = listOf(a.toString(), b.toString()),
                startIndex = 1,
                startPositionMillis = 600_000,
                mediaSourceId = "src",
                audioStreamIndex = 1,
                subtitleStreamIndex = 3,
                mode = PlayMode.NOW,
            ),
            request.toRemoteCommand(),
        )
    }

    @Test
    fun `加入队列的播放指令和越界的序号`() {
        val request = PlayRequest(
            itemIds = listOf(a),
            startPositionTicks = null,
            playCommand = PlayCommand.PLAY_LAST,
            controllingUserId = UUID.randomUUID(),
            startIndex = 5,
        )

        val command = request.toRemoteCommand() as RemoteCommand.Play
        assertEquals(PlayMode.LAST, command.mode)
        assertEquals(0, command.startIndex)
        assertNull(command.startPositionMillis)
        assertNull(request.copy(itemIds = emptyList()).toRemoteCommand())
    }

    @Test
    fun `内容变了的通知，条目 ID 换成带横线的写法`() {
        val plain = "7289ed1e788affa6b5ed5f4690d32ff4"
        val update = LibraryUpdateInfo(
            foldersAddedTo = emptyList(),
            foldersRemovedFrom = emptyList(),
            itemsAdded = listOf(plain),
            itemsRemoved = listOf("125f553850d9afe70e30ec0ba924b74e"),
            itemsUpdated = listOf(plain),
            collectionFolders = listOf(plain),
            isEmpty = false,
        )

        assertEquals(
            ServerChange.LibraryChanged(
                added = true,
                changedIds = setOf(a.toString(), b.toString()),
                libraryIds = setOf(a.toString()),
            ),
            LibraryChangedMessage(data = update, messageId = a).toServerMessage(a.toString()),
        )
        assertEquals(
            ServerChange.UserDataChanged,
            UserDataChangedMessage(data = null, messageId = a).toServerMessage(a.toString()),
        )
        assertNull(LibraryChangedMessage(data = null, messageId = a).toServerMessage(a.toString()))
    }

    @Test
    fun `服务器停下之前说要重启还是关闭`() {
        // 服务器发来的原样
        fun received(type: String) = ApiSerializer
            .decodeSocketMessage(
                "{\"Data\":\"\",\"MessageId\":\"${a.toString().replace("-", "")}\",\"MessageType\":\"$type\"}",
            )
            .toServerMessage(b.toString())
        assertEquals(ServerChange.GoingDown(ServerDown.RESTARTING), received("ServerRestarting"))
        assertEquals(ServerChange.GoingDown(ServerDown.STOPPED), received("ServerShuttingDown"))
    }

    @Test
    fun `播放控制和跳转位置`() {
        assertEquals(
            RemoteCommand.Playstate(PlaystateAction.SEEK, 90_000),
            PlaystateRequest(command = PlaystateCommand.SEEK, seekPositionTicks = 900_000_000).toRemoteCommand(),
        )
        assertEquals(
            RemoteCommand.Playstate(PlaystateAction.PLAY_PAUSE),
            PlaystateRequest(command = PlaystateCommand.PLAY_PAUSE).toRemoteCommand(),
        )
    }

    @Test
    fun `通用指令：换音轨字幕和消息，参数名不分大小写，其他的不处理`() {
        val user = UUID.randomUUID()
        assertEquals(
            RemoteCommand.SetAudioStream(2),
            GeneralCommand(GeneralCommandType.SET_AUDIO_STREAM_INDEX, user, mapOf("Index" to "2"))
                .toServerMessage(a.toString()),
        )
        assertEquals(
            RemoteCommand.SetSubtitleStream(-1),
            GeneralCommand(GeneralCommandType.SET_SUBTITLE_STREAM_INDEX, user, mapOf("index" to "-1"))
                .toServerMessage(a.toString()),
        )
        assertEquals(
            RemoteCommand.DisplayMessage("提醒", "开饭了", 5_000),
            GeneralCommand(
                GeneralCommandType.DISPLAY_MESSAGE,
                user,
                mapOf("Header" to "提醒", "Text" to "开饭了", "TimeoutMs" to "5000"),
            ).toServerMessage(a.toString()),
        )
        assertNull(
            GeneralCommand(GeneralCommandType.DISPLAY_MESSAGE, user, mapOf("Header" to "空"))
                .toServerMessage(a.toString()),
        )
        assertNull(GeneralCommand(GeneralCommandType.VOLUME_UP, user, emptyMap()).toServerMessage(a.toString()))
    }

    @Test
    fun `操作界面的指令都声明了`() {
        assertEquals(
            InterfaceCommands.NAMES,
            SUPPORTED_COMMANDS.map { it.serialName }.toSet().intersect(InterfaceCommands.NAMES),
        )
        assertEquals(
            InterfaceCommand.Press(RemoteButton.UP),
            GeneralCommand(GeneralCommandType.MOVE_UP, a, emptyMap()).toServerMessage(a.toString()),
        )
        assertEquals(
            InterfaceCommand.EnterText("异国日记"),
            GeneralCommand(GeneralCommandType.SEND_STRING, a, mapOf("String" to "异国日记")).toServerMessage(a.toString()),
        )
    }

    @Test
    fun `别的账号发来的按键不接受`() {
        assertNull(GeneralCommand(GeneralCommandType.SELECT, b, emptyMap()).toServerMessage(a.toString()))
        assertNull(GeneralCommand(GeneralCommandType.SELECT, b, emptyMap()).toServerMessage("不是 UUID"))
    }

    private val session = Session(
        ServerInfo("server", "家里", "12.4.0", ServerType.JELLYFIN, "http://nas"),
        UUID.randomUUID().toString(),
        "koi",
        "token",
    )

    private fun socket(api: FakeJellyfinApi): JellyfinSocket {
        val trust = object : X509TrustManager by unused() {
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        val tls = object : ServerTls {
            override val socketFactory =
                SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }.socketFactory
            override val trustManager = trust
            override val hostnameVerifier = HostnameVerifier { _, _ -> false }
        }
        return JellyfinSocket(api.clients, tls, KnownServerRoutes(emptyList())) { emptyFlow() }
    }

    @Test
    fun `同一个会话共用一条连接，给电视改名后换一条`() {
        val api = FakeJellyfinApi { "" }
        val socket = socket(api)
        val before = socket.events(session)
        assertSame(before, socket.events(session))
        api.deviceName = "客厅"
        assertNotSame("服务器按连接上的名字显示这台电视", before, socket.events(session))
    }

    @Test
    fun `让别的设备播放时，位置、版本和轨道都写在地址里`() {
        val api = FakeJellyfinApi { "" }
        val socket = socket(api)
        val play = RemoteCommand.Play(
            itemIds = listOf(a.toString(), "认不出的", b.toString()),
            startPositionMillis = 754_000,
            mediaSourceId = "src",
            audioStreamIndex = 1,
            subtitleStreamIndex = -1,
        )
        val result =
            runBlocking {
                JellyfinRemoteControl(api.clients, socket).playOn(session, OtherDevice("phone", "Pixel 9", null), play)
            }
        assertEquals(ServerResult.Success(Unit), result)
        val query = "audioStreamIndex=1&itemIds=$a&itemIds=$b&mediaSourceId=src&playCommand=PlayNow&startIndex=0" +
            "&startPositionTicks=7540000000&subtitleStreamIndex=-1"
        assertEquals(listOf("POST /Sessions/phone/Playing $query"), api.requests.toList())
    }
}
