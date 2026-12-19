package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.PlayMode
import io.github.gladtbam.koi.core.model.PlaystateAction
import io.github.gladtbam.koi.core.model.RemoteCommand
import java.util.UUID
import org.jellyfin.sdk.model.api.GeneralCommand
import org.jellyfin.sdk.model.api.GeneralCommandType
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlayRequest
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.PlaystateRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
            GeneralCommand(GeneralCommandType.SET_AUDIO_STREAM_INDEX, user, mapOf("Index" to "2")).toRemoteCommand(),
        )
        assertEquals(
            RemoteCommand.SetSubtitleStream(-1),
            GeneralCommand(GeneralCommandType.SET_SUBTITLE_STREAM_INDEX, user, mapOf("index" to "-1")).toRemoteCommand(),
        )
        assertEquals(
            RemoteCommand.DisplayMessage("提醒", "开饭了", 5_000),
            GeneralCommand(
                GeneralCommandType.DISPLAY_MESSAGE,
                user,
                mapOf("Header" to "提醒", "Text" to "开饭了", "TimeoutMs" to "5000"),
            ).toRemoteCommand(),
        )
        assertNull(GeneralCommand(GeneralCommandType.DISPLAY_MESSAGE, user, mapOf("Header" to "空")).toRemoteCommand())
        assertNull(GeneralCommand(GeneralCommandType.VOLUME_UP, user, emptyMap()).toRemoteCommand())
    }
}
