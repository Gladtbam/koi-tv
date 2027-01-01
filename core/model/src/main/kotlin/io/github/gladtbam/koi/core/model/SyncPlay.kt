package io.github.gladtbam.koi.core.model

import java.time.Instant
import kotlinx.coroutines.flow.Flow

/** 账号能不能用“一起看”（服务器用户设置里的“一起看”权限）。 */
enum class SyncPlayAccess {
    NONE,
    JOIN,
    CREATE_AND_JOIN,
}

/** 组的播放状态。WAITING 是在等有人缓冲好（比如刚有人加入、换了一集）。 */
enum class SyncPlayGroupState { IDLE, WAITING, PAUSED, PLAYING }

data class SyncPlayGroup(
    val id: String,
    val name: String,
    val state: SyncPlayGroupState,
    /** 组里的人（用户名）。同一个用户只出现一次，同一账号在几台设备上也算一个。 */
    val participants: List<String>,
)

/** 播放列表里的一项。同一个条目在列表里出现两次时 [playlistItemId] 不同。 */
data class SyncPlayQueueItem(val itemId: String, val playlistItemId: String)

/** 播放列表为什么变了：前四种要重新加载正在播的一项，其他的只是列表本身变了。 */
enum class SyncPlayQueueReason { NEW_PLAYLIST, SET_CURRENT_ITEM, NEXT_ITEM, PREVIOUS_ITEM, REMOVE_ITEMS, OTHER }

data class SyncPlayQueue(
    val reason: SyncPlayQueueReason,
    /** 服务器上这份列表最后变动的时间，用来丢掉晚到的旧列表。 */
    val lastUpdate: Instant,
    val items: List<SyncPlayQueueItem>,
    val playingIndex: Int,
    /** 从哪里开始播。组正在播时服务器已经加上了过去的时间。 */
    val startPositionMillis: Long,
) {
    val current: SyncPlayQueueItem? get() = items.getOrNull(playingIndex)
    val hasNext: Boolean get() = playingIndex in 0 until items.lastIndex
    val hasPrevious: Boolean get() = playingIndex > 0 && playingIndex <= items.lastIndex
}

enum class SyncPlayCommandType { UNPAUSE, PAUSE, SEEK, STOP }

/** 服务器要组里每个人在 [at]（服务器时间）做的事。 */
data class SyncPlayCommand(
    val type: SyncPlayCommandType,
    val at: Instant,
    val emittedAt: Instant,
    val positionMillis: Long,
    val playlistItemId: String?,
)

/** 服务器通过 WebSocket 发来的一起看消息。 */
sealed interface SyncPlayEvent {
    /** 加入了组（新建的也一样）。[at] 之前发出的指令不属于这次加入，要丢掉。 */
    data class Joined(val group: SyncPlayGroup, val at: Instant) : SyncPlayEvent

    /** 连上了服务器，包括断线后重新连上。 */
    data object Connected : SyncPlayEvent

    data object Left : SyncPlayEvent

    /** 服务器说这台设备不在任何组里。断线时它会把设备算作走了，不另外通知。 */
    data object NotInGroup : SyncPlayEvent

    /** 要加入的组已经没有了。 */
    data object GroupGone : SyncPlayEvent

    /** 组在播的内容有这个账号看不了的。 */
    data object LibraryAccessDenied : SyncPlayEvent

    data class UserJoined(val userName: String) : SyncPlayEvent

    data class UserLeft(val userName: String) : SyncPlayEvent

    data class StateChanged(val state: SyncPlayGroupState) : SyncPlayEvent

    data class QueueChanged(val queue: SyncPlayQueue) : SyncPlayEvent

    data class Command(val command: SyncPlayCommand) : SyncPlayEvent
}

/** 对一次服务器时间的测量：服务器收到请求和发出回复的时间。 */
data class ServerClockReading(val requestReceived: Instant, val responseSent: Instant)

/**
 * 一起看（Jellyfin 的 SyncPlay）。Emby 没有这个功能：账号的权限（[AccountInfo.syncPlay]）是 [SyncPlayAccess.NONE]，
 * 请求返回 [ServerError.NOT_SUPPORTED]，[events] 什么都不发。
 *
 * 加入、播放、暂停这些请求的结果都从 [events] 回来，请求本身成功只表示服务器收到了。
 */
interface SyncPlayService {
    suspend fun groups(session: Session): ServerResult<List<SyncPlayGroup>>

    suspend fun createGroup(session: Session, name: String): ServerResult<Unit>

    suspend fun joinGroup(session: Session, groupId: String): ServerResult<Unit>

    suspend fun leaveGroup(session: Session): ServerResult<Unit>

    /** 让组从 [itemId] 开始播。剧集的一集会连同后面的几集一起放进播放列表，播完自动接下一集。 */
    suspend fun play(session: Session, itemId: String, startPositionMillis: Long): ServerResult<Unit>

    suspend fun pause(session: Session): ServerResult<Unit>

    suspend fun unpause(session: Session): ServerResult<Unit>

    suspend fun seek(session: Session, positionMillis: Long): ServerResult<Unit>

    suspend fun nextItem(session: Session, playlistItemId: String): ServerResult<Unit>

    suspend fun previousItem(session: Session, playlistItemId: String): ServerResult<Unit>

    /** 告诉组这台设备在缓冲，组会暂停等它。[at] 是服务器时间。 */
    suspend fun buffering(
        session: Session,
        at: Instant,
        positionMillis: Long,
        isPlaying: Boolean,
        playlistItemId: String,
    ): ServerResult<Unit>

    /** 告诉组这台设备准备好了。 */
    suspend fun ready(
        session: Session,
        at: Instant,
        positionMillis: Long,
        isPlaying: Boolean,
        playlistItemId: String,
    ): ServerResult<Unit>

    /** 到服务器的延迟，服务器按组里最大的延迟安排开始播放的时间。 */
    suspend fun ping(session: Session, pingMillis: Long): ServerResult<Unit>

    /** true 时组不再等这台设备缓冲（比如退出了播放页还留在组里）。 */
    suspend fun setIgnoreWait(session: Session, ignore: Boolean): ServerResult<Unit>

    suspend fun serverClock(session: Session): ServerResult<ServerClockReading>

    fun events(session: Session): Flow<SyncPlayEvent>
}
