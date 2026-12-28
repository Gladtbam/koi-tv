package io.github.gladtbam.koi.core.model

/** 同一个账号开着的另一台设备，能播放视频，也能被遥控：手机、网页，或者另一台电视。 */
data class OtherDevice(
    /** 服务器给那台设备的会话的编号，让它播放时用。 */
    val sessionId: String,
    /** 设备自己报的名字，比如“Pixel 9”“Chrome”。 */
    val name: String,
    /** 上面开着的应用，比如“Jellyfin Web”；和名字一样或者没报时为 null。 */
    val app: String?,
    /** 正在播别的，让它播放时会换掉。 */
    val isPlaying: Boolean = false,
)
