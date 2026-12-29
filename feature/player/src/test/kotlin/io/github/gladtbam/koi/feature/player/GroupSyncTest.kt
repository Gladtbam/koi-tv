package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.SyncPlayCommand
import io.github.gladtbam.koi.core.model.SyncPlayCommandType
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupSyncTest {

    private val at: Instant = Instant.parse("2026-12-20T10:00:00.500Z")

    private fun command(
        type: SyncPlayCommandType = SyncPlayCommandType.UNPAUSE,
        position: Long = 60_000,
        pid: String? = "p1",
    ) = SyncPlayCommand(type, at = at, emittedAt = at.minusMillis(500), positionMillis = position, playlistItemId = pid)

    @Test
    fun `还没到开始时间：本地落后不跳，到时间再播`() {
        assertEquals(
            GroupSync.UnpausePlan(seekTo = null, playAfterMillis = 400),
            GroupSync.unpause(400, 60_000, 59_500),
        )
        assertEquals(
            GroupSync.UnpausePlan(seekTo = null, playAfterMillis = 400),
            GroupSync.unpause(400, 60_000, 60_300),
        )
    }

    @Test
    fun `还没到开始时间：本地超前太多先跳回组的位置`() {
        assertEquals(
            GroupSync.UnpausePlan(seekTo = 60_000, playAfterMillis = 400),
            GroupSync.unpause(400, 60_000, 61_000),
        )
    }

    @Test
    fun `已经晚了：马上播，差得多才按晚了多久往后跳`() {
        assertEquals(
            GroupSync.UnpausePlan(seekTo = 61_500, playAfterMillis = 0),
            GroupSync.unpause(-1_500, 60_000, 60_000),
        )
        assertEquals(
            GroupSync.UnpausePlan(seekTo = null, playAfterMillis = 0),
            GroupSync.unpause(-1_500, 60_000, 61_300),
        )
    }

    @Test
    fun `播放中组应在的位置随时间往后推`() {
        assertEquals(65_000, GroupSync.expectedPosition(command(), 5_000))
        assertEquals(60_000, GroupSync.expectedPosition(command(), -300))
    }

    @Test
    fun `差距大时才跳过去追上，两次追赶之间要隔一会儿`() {
        val cooled = GroupSync.CORRECTION_COOLDOWN_MS
        assertNull(GroupSync.correction(70_000, 69_200, cooled))
        assertEquals(70_000L, GroupSync.correction(70_000, 68_800, cooled))
        assertEquals(70_000L, GroupSync.correction(70_000, 71_500, cooled))
        assertNull(GroupSync.correction(70_000, 68_000, cooled - 1))
    }

    @Test
    fun `服务器重发的同一条指令认得出来`() {
        assertTrue(GroupSync.isDuplicate(command(), command()))
        assertFalse(GroupSync.isDuplicate(command(), null))
        assertFalse(GroupSync.isDuplicate(command(), command(SyncPlayCommandType.PAUSE)))
        assertFalse(GroupSync.isDuplicate(command(), command(position = 61_000)))
        assertFalse(GroupSync.isDuplicate(command(), command(pid = "p2")))
    }
}
