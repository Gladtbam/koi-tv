package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 媒体服务器类型。两家接口已分叉，各用一套适配器。 */
@Serializable
enum class ServerType(
    /** 产品名，界面上原样显示，不翻译。 */
    val productName: String,
) {
    JELLYFIN("Jellyfin"),
    EMBY("Emby"),
}

/** 统一的服务器信息，来自服务器的公开信息接口。 */
@Serializable
data class ServerInfo(
    val id: String,
    val name: String,
    val version: String,
    val type: ServerType,
    /** 实际连通的地址，已补全协议和端口，例如 `http://192.168.1.10:8096`。所有请求都用它。 */
    val baseUrl: String,
    /**
     * 用户给这台服务器填的几个地址（比如局域网和外网），按尝试的先后；[baseUrl] 是其中正在用的一个。
     * 没有另外填过地址时是空的，见 [allAddresses]。
     */
    val addresses: List<String> = emptyList(),
    /** 用户给它填的网卡地址，打开 Koi 时用来把它从休眠中唤醒；没填过为 null。见 [WakeOnLan]。 */
    val macAddress: String? = null,
    /** 用户允许跟不上播放时用几个连接同时读它的视频。服务器可能不是用户自己的，会当成滥用，所以默认不允许。 */
    val parallelLoading: Boolean = false,
    /** 几个地址里自动用最快的，局域网的仍然优先；false 时按 [addresses] 的先后。 */
    val fastestAddress: Boolean = false,
) {
    val allAddresses: List<String> get() = addresses.ifEmpty { listOf(baseUrl) }
}

/** 局域网里自动发现的服务器。还没连接过，只知道名字和地址。 */
data class DiscoveredServer(
    val id: String,
    val name: String,
    val address: String,
)

/**
 * 播放方式，按优先级排列：能直连就不转封装，能转封装就不转码。
 * 转封装和转码都是服务器生成的 HLS 流，转封装时视频原样转发，只换容器或音频。
 */
enum class PlayMethod {
    DIRECT_PLAY,
    DIRECT_STREAM,
    TRANSCODE,
}
