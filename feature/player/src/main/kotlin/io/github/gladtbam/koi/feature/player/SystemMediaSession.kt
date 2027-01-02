package io.github.gladtbam.koi.feature.player

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.SeekSeconds
import java.util.UUID

/** 系统（蓝牙耳机和键盘的播放键、语音助手、手机上的电视遥控器）发来的操作，由播放页执行。 */
internal interface SystemMediaCommands {
    fun play()

    fun pause()

    fun seekTo(positionMillis: Long)

    fun nextEpisode()

    fun previousEpisode()

    fun stop()
}

/**
 * 向系统登记正在播放的内容，系统据此显示片名和进度，并把播放控制交给 Koi。
 *
 * 第一次 [show] 时才登记。换集、换播放方式时播放器会换一个，会话一直是同一个：[show] 换内容，[player] 换播放器。
 * 只告诉系统片名、剧名、集号、片长和进度，不带视频和图片的地址，免得把服务器地址交给别的应用。
 * 只在主线程上使用，用完调用 [release]。
 */
@OptIn(UnstableApi::class)
internal class SystemMediaSession(private val context: Context, commands: SystemMediaCommands) {

    private val sessionPlayer = SessionPlayer(commands)

    private var session: MediaSession? = null

    /** 正在用的播放器；换播放器之前要先设成 null。 */
    var player: Player?
        get() = sessionPlayer.delegate
        set(value) {
            sessionPlayer.delegate = value
        }

    /** 换成 [item]；[seekSeconds] 是系统的“快退”“快进”走几秒，[queue] 决定系统上能不能换到上一个、下一个，投屏时没有。 */
    fun show(item: MediaItem, seekSeconds: SeekSeconds, queue: PlayQueue? = null) {
        sessionPlayer.show(item, seekSeconds, queue)
        if (session != null) return
        // 退出播放页马上又开始播放时，新旧两个会话可能同时存在一小会儿，标识不能相同
        session = MediaSession.Builder(context, sessionPlayer).setId(UUID.randomUUID().toString()).build()
    }

    fun release() {
        player = null
        session?.release()
        session = null
    }
}

/** 给系统看的播放器：状态照 [delegate]，操作交给 [commands]（跟着一起看的组时由组决定），不直接动播放器。 */
@OptIn(UnstableApi::class)
private class SessionPlayer(private val commands: SystemMediaCommands) : SimpleBasePlayer(Looper.getMainLooper()) {

    private var item: MediaItem? = null
    private var seekSeconds = SeekSeconds()
    private var queue: PlayQueue? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = invalidateState()
    }

    var delegate: Player? = null
        set(value) {
            if (field === value) return
            field?.removeListener(listener)
            field = value
            value?.addListener(listener)
            invalidateState()
        }

    fun show(item: MediaItem, seekSeconds: SeekSeconds, queue: PlayQueue?) {
        this.item = item
        this.seekSeconds = seekSeconds
        this.queue = queue
        invalidateState()
    }

    override fun getState(): State {
        val item = item ?: return State.Builder().build()
        val player = delegate
        val durationMs = player?.duration?.takeIf { it != C.TIME_UNSET } ?: item.runTimeMillis
        val state = State.Builder()
            .setAvailableCommands(SystemMediaInfo.commands(item, queue))
            .setPlaylist(listOf(playlistItem(item, durationMs)))
            .setSeekBackIncrementMs(seekSeconds.backMillis)
            .setSeekForwardIncrementMs(seekSeconds.forwardMillis)
        // 正在换播放器时没有状态可报，保持默认的空闲
        if (player != null) {
            state.setPlaybackState(player.playbackState)
                .setPlayWhenReady(player.playWhenReady, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackSuppressionReason(player.playbackSuppressionReason)
                .setPlaybackParameters(player.playbackParameters)
                .setContentPositionMs(player.currentPosition)
        }
        return state.build()
    }

    private fun playlistItem(item: MediaItem, durationMs: Long?): MediaItemData {
        val metadata = MediaMetadata.Builder()
            .setTitle(SystemMediaInfo.title(item))
            .setArtist(SystemMediaInfo.subtitle(item))
            .setDurationMs(durationMs)
            .setMediaType(
                when (item.type) {
                    MediaType.MOVIE -> MediaMetadata.MEDIA_TYPE_MOVIE
                    MediaType.EPISODE -> MediaMetadata.MEDIA_TYPE_TV_SHOW
                    else -> MediaMetadata.MEDIA_TYPE_VIDEO
                },
            )
            .setIsPlayable(true)
            .build()
        return MediaItemData.Builder(item.id)
            .setMediaItem(Media3Item.Builder().setMediaId(item.id).setMediaMetadata(metadata).build())
            .setDurationUs(durationMs?.let { it * 1000 } ?: C.TIME_UNSET)
            .setIsSeekable(true)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> =
        done { if (playWhenReady) commands.play() else commands.pause() }

    override fun handleStop(): ListenableFuture<*> = done { commands.stop() }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> = done {
        when (seekCommand) {
            COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> commands.nextEpisode()
            COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> commands.previousEpisode()
            else -> commands.seekTo(if (positionMs == C.TIME_UNSET) 0 else positionMs)
        }
    }

    /** 命令发出去就算办完：播放器真的变了会再报告一次状态。 */
    private inline fun done(action: () -> Unit): ListenableFuture<*> {
        action()
        return Futures.immediateVoidFuture()
    }
}

/** 告诉系统的片名和可用的操作。片名显示在 Koi 外面，写法不跟 Koi 的界面语言走。 */
internal object SystemMediaInfo {
    /** 剧集显示剧名，其余显示片名。 */
    fun title(item: MediaItem): String = item.seriesName?.takeIf { item.type == MediaType.EPISODE } ?: item.name

    /** 剧集的第二行，比如“S1E3 · 集名”；不是剧集时为 null。 */
    fun subtitle(item: MediaItem): String? {
        if (item.type != MediaType.EPISODE || item.seriesName == null) return null
        val season = item.seasonNumber
        val number = item.episodeNumbers?.let { numbers ->
            val episode = listOf(numbers.first, numbers.last).distinct().joinToString("–")
            when (season) {
                null -> "E$episode"
                0 -> "SP$episode"
                else -> "S${season}E$episode"
            }
        }
        return listOfNotNull(number, item.name).joinToString(" · ")
    }

    /** 剧集才有上一集、下一集，分段影片才有上一段、下一段；播放队列里前后还有时都有。 */
    @OptIn(UnstableApi::class)
    fun commands(item: MediaItem, queue: PlayQueue?): Player.Commands = Player.Commands.Builder()
        .addAll(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_STOP,
            Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK,
            Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
            Player.COMMAND_GET_TIMELINE,
            Player.COMMAND_GET_METADATA,
        )
        .addIf(Player.COMMAND_SEEK_TO_NEXT, item.canGoNext || queue?.hasNext == true)
        .addIf(Player.COMMAND_SEEK_TO_PREVIOUS, item.canGoPrevious || queue?.hasPrevious == true)
        .build()
}
