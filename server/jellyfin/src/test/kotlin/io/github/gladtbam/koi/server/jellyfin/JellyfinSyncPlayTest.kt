package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.SyncPlayAccess
import io.github.gladtbam.koi.core.model.SyncPlayCommand
import io.github.gladtbam.koi.core.model.SyncPlayCommandType
import io.github.gladtbam.koi.core.model.SyncPlayEvent
import io.github.gladtbam.koi.core.model.SyncPlayGroup
import io.github.gladtbam.koi.core.model.SyncPlayGroupState
import io.github.gladtbam.koi.core.model.SyncPlayQueue
import io.github.gladtbam.koi.core.model.SyncPlayQueueItem
import io.github.gladtbam.koi.core.model.SyncPlayQueueReason
import java.time.Instant
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.model.api.SyncPlayCommandMessage
import org.jellyfin.sdk.model.api.SyncPlayGroupUpdateMessage
import org.jellyfin.sdk.model.api.SyncPlayUserAccessType
import org.junit.Assert.assertEquals
import org.junit.Test

/** 服务器经 WebSocket 发来的一起看消息（字段和 Jellyfin 实际发的一样），解析后换成 Koi 的事件。 */
class JellyfinSyncPlayTest {

    private val groupId = "0d8f3b2a-5c1e-4f6a-9b7d-2e4c6a8b0f13"
    private val item1 = "a883acd9-902f-bafb-fa71-2e1a40073025"
    private val item2 = "70a4dddf-0000-4000-8000-000000000002"
    private val playlistItem1 = "7b8fb2ed-ae81-4378-be54-c00587d62250"
    private val playlistItem2 = "80f00e4a-7eaa-4c58-a090-4aed420f7a2b"

    private fun groupUpdate(type: String, data: String): SyncPlayEvent? {
        val text = """{"MessageType":"SyncPlayGroupUpdate","MessageId":"6a1f0d2e-3b4c-4d5e-8f60-718293a4b5c6",""" +
            """"Data":{"GroupId":"$groupId","Type":"$type","Data":$data}}"""
        return (ApiSerializer.decodeSocketMessage(text) as SyncPlayGroupUpdateMessage).data?.toEvent()
    }

    @Test
    fun `加入组`() {
        val event = groupUpdate(
            "GroupJoined",
            """{"GroupId":"$groupId","GroupName":"koi 的一起看","State":"Playing","Participants":["koi","家人"],""" +
                """"LastUpdatedAt":"2026-12-21T03:22:59.532Z"}""",
        )

        assertEquals(
            SyncPlayEvent.Joined(
                SyncPlayGroup(groupId, "koi 的一起看", SyncPlayGroupState.PLAYING, listOf("koi", "家人")),
                Instant.parse("2026-12-21T03:22:59.532Z"),
            ),
            event,
        )
    }

    @Test
    fun `播放列表换成毫秒，按服务器给的序号找当前一项`() {
        val event = groupUpdate(
            "PlayQueue",
            """{"Reason":"NextItem","LastUpdate":"2026-12-21T03:33:18.079Z",""" +
                """"Playlist":[{"ItemId":"$item1","PlaylistItemId":"$playlistItem1"},{"ItemId":"$item2",""" +
                """"PlaylistItemId":"$playlistItem2"}],""" +
                """"PlayingItemIndex":1,"StartPositionTicks":1295770000,"IsPlaying":true,"ShuffleMode":"Sorted",""" +
                """"RepeatMode":"RepeatNone"}""",
        )

        val queue = SyncPlayQueue(
            reason = SyncPlayQueueReason.NEXT_ITEM,
            lastUpdate = Instant.parse("2026-12-21T03:33:18.079Z"),
            items = listOf(SyncPlayQueueItem(item1, playlistItem1), SyncPlayQueueItem(item2, playlistItem2)),
            playingIndex = 1,
            startPositionMillis = 129_577,
        )
        assertEquals(SyncPlayEvent.QueueChanged(queue), event)
        assertEquals(SyncPlayQueueItem(item2, playlistItem2), queue.current)
    }

    @Test
    fun `组的状态和有人加入、离开`() {
        assertEquals(
            SyncPlayEvent.StateChanged(SyncPlayGroupState.WAITING),
            groupUpdate("StateUpdate", """{"State":"Waiting","Reason":"Buffer"}"""),
        )
        assertEquals(SyncPlayEvent.UserJoined("家人"), groupUpdate("UserJoined", "\"家人\""))
        assertEquals(SyncPlayEvent.UserLeft("家人"), groupUpdate("UserLeft", "\"家人\""))
        assertEquals(SyncPlayEvent.NotInGroup, groupUpdate("NotInGroup", "\"$groupId\""))
    }

    @Test
    fun `指令的时间换成绝对时间，位置换成毫秒`() {
        val text = """{"MessageType":"SyncPlayCommand","MessageId":"6a1f0d2e-3b4c-4d5e-8f60-718293a4b5c7",""" +
            """"Data":{"GroupId":"$groupId","PlaylistItemId":"$playlistItem1","When":"2026-12-21T03:30:20.580Z",""" +
            """"PositionTicks":19783150000,"Command":"Unpause","EmittedAt":"2026-12-21T03:30:20.080Z"}}"""

        val command = (ApiSerializer.decodeSocketMessage(text) as SyncPlayCommandMessage).data?.toCommand()

        assertEquals(
            SyncPlayCommand(
                type = SyncPlayCommandType.UNPAUSE,
                at = Instant.parse("2026-12-21T03:30:20.580Z"),
                emittedAt = Instant.parse("2026-12-21T03:30:20.080Z"),
                positionMillis = 1_978_315,
                playlistItemId = playlistItem1,
            ),
            command,
        )
    }

    @Test
    fun `账号的一起看权限`() {
        assertEquals(SyncPlayAccess.CREATE_AND_JOIN, SyncPlayUserAccessType.CREATE_AND_JOIN_GROUPS.toAccess())
        assertEquals(SyncPlayAccess.JOIN, SyncPlayUserAccessType.JOIN_GROUPS.toAccess())
        assertEquals(SyncPlayAccess.NONE, SyncPlayUserAccessType.NONE.toAccess())
        assertEquals(SyncPlayAccess.NONE, null.toAccess())
    }
}
