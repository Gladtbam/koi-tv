package io.github.gladtbam.koi.feature.player

import android.content.Context
import androidx.media3.common.Player
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.SeekSeconds

/** 告诉系统正在播什么，第一次开始播放时才登记；系统发来的操作和播放页上的走同样的路。 */
internal class PlayerMediaSession(private val context: Context, private val commands: SystemMediaCommands) {
    private var session: SystemMediaSession? = null

    /** 换播放器之前要先设成 null。还没登记时不用管。 */
    var player: Player?
        get() = session?.player
        set(value) {
            session?.player = value
        }

    fun show(item: MediaItem, seekSeconds: SeekSeconds, queue: PlayQueue) {
        val session = session ?: SystemMediaSession(context, commands).also { session = it }
        session.show(item, seekSeconds, queue)
    }

    fun release() {
        session?.release()
    }
}

/**
 * 系统发来的操作交给播放页的 [actions]。耳机上的键、语音也说明还有人在看：睡眠定时正在提示的话取消掉，再照常执行。
 * 童锁开着时不执行：遥控器上的媒体键、语音键也可能从这里来。手机遥控走 [RemoteCommands]，拿着手机的是大人，照常能用。
 */
internal class AttendedCommands(
    private val childLock: ChildLock,
    private val actions: PlayerActions,
    private val finish: () -> Unit,
) : SystemMediaCommands {
    override fun play() = attended(actions::play)

    override fun pause() = attended(actions::pause)

    override fun seekTo(positionMillis: Long) = attended { actions.seekTo(positionMillis) }

    override fun nextEpisode() = attended(actions::playNextEpisode)

    override fun previousEpisode() = attended(actions::playPreviousEpisode)

    override fun stop() = attended(finish)

    private inline fun attended(action: () -> Unit) {
        if (childLock.active.value) {
            childLock.hint()
            return
        }
        actions.sleep.dismissPrompt()
        action()
    }
}
