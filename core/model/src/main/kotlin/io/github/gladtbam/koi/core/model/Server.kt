package io.github.gladtbam.koi.core.model

/** 媒体服务器类型。两家接口已分叉，各用一套适配器。 */
enum class ServerType {
    JELLYFIN,
    EMBY,
}

/** 统一的服务器信息，来自服务器的公开信息接口。 */
data class ServerInfo(
    val id: String,
    val name: String,
    val version: String,
    val type: ServerType,
    val baseUrl: String,
)

/** 播放方式，按优先级排列：能直连就不转封装，能转封装就不转码。 */
enum class PlayMethod {
    DIRECT_PLAY,
    DIRECT_STREAM,
    TRANSCODE,
}
