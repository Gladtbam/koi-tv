package io.github.gladtbam.koi.core.model

import kotlinx.coroutines.flow.Flow

/**
 * 手机上的 Jellyfin、Emby 应用（或网页）遥控 Koi 时发来的指令。
 * 音轨、字幕的序号都是服务器上的流序号，和 [PlaybackRequest] 里的一样。
 */
sealed interface RemoteCommand : ServerMessage {

    /** 播放 [itemIds] 里第 [startIndex] 个。[startPositionMillis] 为 null 时从头播放。 */
    data class Play(
        val itemIds: List<String>,
        val startIndex: Int = 0,
        val startPositionMillis: Long? = null,
        val mediaSourceId: String? = null,
        val audioStreamIndex: Int? = null,
        val subtitleStreamIndex: Int? = null,
        val mode: PlayMode = PlayMode.NOW,
    ) : RemoteCommand

    /**
     * 播放控制：暂停、继续、停止、跳转、上一集和下一集。
     * [seekPositionMillis] 在 [PlaystateAction.SEEK] 时是目标位置，在 [PlaystateAction.SEEK_RELATIVE] 时是前后移动多少（负数往回）。
     */
    data class Playstate(val action: PlaystateAction, val seekPositionMillis: Long? = null) : RemoteCommand

    data class SetAudioStream(val index: Int) : RemoteCommand

    /** [index] 为 [PlaybackRequest.SUBTITLES_OFF] 时关闭字幕。 */
    data class SetSubtitleStream(val index: Int) : RemoteCommand

    /** 在屏幕上显示一条消息；[timeoutMillis] 为 null 时显示默认的时长。 */
    data class DisplayMessage(val header: String?, val text: String, val timeoutMillis: Long?) : RemoteCommand
}

/** 手机上的遥控页面操作 Koi 的界面，和拿着遥控器一样，浏览和播放时都能用。 */
sealed interface InterfaceCommand : ServerMessage {

    data class Press(val button: RemoteButton) : InterfaceCommand

    /** 在手机上打好的一段文字，填进输入框，换掉原来的。 */
    data class EnterText(val text: String) : InterfaceCommand

    data class Open(val page: RemotePage) : InterfaceCommand
}

enum class RemoteButton {
    UP,
    DOWN,
    LEFT,
    RIGHT,
    SELECT,
    BACK,

    /** 按住确认键：卡片上打开菜单，播放时打开控制栏。 */
    MENU,
}

enum class RemotePage { HOME, SEARCH, SETTINGS }

enum class PlayMode {
    NOW,

    /** 加到播放队列里，在当前这一个之后播放。 */
    NEXT,

    /** 加到播放队列的最后。 */
    LAST,
}

enum class PlaystateAction {
    PAUSE,
    UNPAUSE,
    PLAY_PAUSE,
    STOP,
    SEEK,

    /** Emby 才有：从当前位置前后移动。 */
    SEEK_RELATIVE,
    REWIND,
    FAST_FORWARD,
    NEXT_TRACK,
    PREVIOUS_TRACK,
}

/** 让 Koi 可以被手机遥控，同时接收服务器上内容变了的通知：两件事走同一条连接。也能看别的设备在播什么，让它停下、让它播放。 */
interface RemoteControlService {

    /**
     * 告诉服务器 Koi 能被遥控，并保持和服务器的连接，不断给出收到的消息。开始收集时连接，停止收集时断开。
     * 连接断了会自己重连；令牌失效时不再连。服务器不让这个账号遥控时照样连着，内容变了的通知不需要权限。
     */
    fun messages(session: Session): Flow<ServerMessage>

    /** 这个账号正在别的设备上看的，刚有动静的在前。 */
    suspend fun playingElsewhere(session: Session): ServerResult<List<PlayingElsewhere>>

    /** 让 [playing] 所在的设备停止播放，看到了哪里由它报给服务器。 */
    suspend fun stopElsewhere(session: Session, playing: PlayingElsewhere): ServerResult<Unit>

    /** 这个账号开着的、能让它播放视频的其他设备，刚有动静的在前。 */
    suspend fun otherDevices(session: Session): ServerResult<List<OtherDevice>>

    /** 让 [device] 马上播放 [play]，不看 [RemoteCommand.Play.mode]。成功只表示服务器转达了，那台设备不一定播得起来。 */
    suspend fun playOn(session: Session, device: OtherDevice, play: RemoteCommand.Play): ServerResult<Unit>
}

/** 要播放的那一个，从遥控端给的位置开始；没给位置时从头播放。一次发来好几个时带上整个队列。 */
fun RemoteCommand.Play.toPlaybackRequest(): PlaybackRequest {
    val start = startIndex.coerceIn(0, itemIds.lastIndex)
    // 太长时去掉离开始的那个远的：打开播放页要把整个队列传过去，系统限制了大小
    val dropped = start.coerceAtMost((itemIds.size - MAX_QUEUE_SIZE).coerceAtLeast(0))
    return PlaybackRequest(
        itemId = itemIds[start],
        mediaSourceId = mediaSourceId,
        startPositionMillis = startPositionMillis ?: 0,
        audioStreamIndex = audioStreamIndex,
        subtitleStreamIndex = subtitleStreamIndex,
        queue = if (itemIds.size > 1) itemIds.drop(dropped).take(MAX_QUEUE_SIZE) else emptyList(),
        queueIndex = start - dropped,
    )
}

/** 一次最多收这么多个，几百集的剧也够。 */
const val MAX_QUEUE_SIZE = 1_000
