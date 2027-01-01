package io.github.gladtbam.koi.feature.player

import androidx.media3.common.C
import androidx.media3.common.Player
import io.github.gladtbam.koi.core.data.syncplay.ServerClock
import io.github.gladtbam.koi.core.model.SyncPlayCommand
import io.github.gladtbam.koi.core.model.SyncPlayCommandType
import io.github.gladtbam.koi.core.model.SyncPlayQueueItem

/** 组现在该播到哪里，从最近一条指令算起；播放中差得多时跳过去追上。 */
internal class GroupProgress(private val clock: ServerClock, private val elapsedRealtime: () -> Long) {
    private var lastCommand: SyncPlayCommand? = null
    private val catchUp = GroupCatchUp()

    private var sameSeeks = 0

    /** 说了准备好，服务器还是一再让跳到同一个地方：组播过了这台电视上的片尾，到不了那里。 */
    val cannotReach: Boolean get() = sameSeeks >= MAX_SAME_SEEKS

    fun isSame(command: SyncPlayCommand): Boolean = GroupSync.isDuplicate(command, lastCommand)

    fun follow(command: SyncPlayCommand) {
        sameSeeks = if (command.type == SyncPlayCommandType.SEEK && isSame(command)) sameSeeks + 1 else 0
        lastCommand = command
        if (command.type == SyncPlayCommandType.UNPAUSE) catchUp.started(elapsedRealtime())
    }

    /**
     * 卡住时告诉过组，大家停下来等。缓冲好后这台设备自己接着播，服务器让其他人等它播到他们停下的地方，再一起继续，
     * 不会另外给它发指令：组的进度从这里重新算起。还按卡住之前的算，就会跳到所有人前面去。
     * 没能告诉组的（断了网），组没有停，还照原来的算，跳过去追上。
     */
    fun continueFrom(position: Long, item: SyncPlayQueueItem) {
        val now = clock.serverNow()
        follow(SyncPlayCommand(SyncPlayCommandType.UNPAUSE, now, now, position, item.playlistItemId))
    }

    /** 跳转引起的短暂缓冲不告诉组。 */
    fun correct(p: Player) {
        val command = lastCommand?.takeIf { it.type == SyncPlayCommandType.UNPAUSE } ?: return
        if (!p.isPlaying || p.playbackState != Player.STATE_READY) return
        val expected = GroupSync.expectedPosition(command, -clock.millisUntil(command.at))
        val duration = p.duration.takeIf { it != C.TIME_UNSET }
        catchUp.target(expected, p.currentPosition, duration, elapsedRealtime())?.let(p::seekTo)
    }

    /** 卡住了很久才好：正在量的那次跳转，花的时间不能算。 */
    fun recovered() = catchUp.interrupted()

    fun reset() {
        lastCommand = null
        sameSeeks = 0
        catchUp.reset()
    }

    private companion object {
        const val MAX_SAME_SEEKS = 3
    }
}
