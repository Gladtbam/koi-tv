package io.github.gladtbam.koi.core.model

import kotlinx.coroutines.flow.Flow

/**
 * 连接和登录服务器。
 *
 * 界面只依赖这个接口，Jellyfin 和 Emby 各自实现一份。
 */
interface ServerAuthenticator {

    /** 在局域网里广播查找服务器，每找到一台就发出一次，搜索结束后 Flow 完成。 */
    fun discoverLocalServers(): Flow<DiscoveredServer>

    /** 按用户输入的地址找到可用的服务器。地址可以省略协议和端口。 */
    suspend fun connect(address: String): ServerResult<ServerInfo>

    /**
     * [address]（写了协议的地址）上是不是服务器 [server]，用服务器 ID 认，不带令牌。
     * 没写端口时也试服务器的默认端口。
     */
    suspend fun checkAddress(server: ServerInfo, address: String): AddressCheck

    /** 用用户名和密码登录。密码可以为空。 */
    suspend fun authenticateByName(server: ServerInfo, username: String, password: String): ServerResult<Session>

    /** 服务器是否开启了快速连接。查询失败时按未开启处理。 */
    suspend fun isQuickConnectEnabled(server: ServerInfo): Boolean

    /**
     * 发起快速连接，等用户在另一台已登录的设备上批准。
     *
     * 代码过期后自动换新代码继续等，直到授权成功或失败；不再需要时取消收集即可。
     */
    fun quickConnect(server: ServerInfo): Flow<QuickConnectState>

    /**
     * 批准别的设备发起的快速连接：显示着 [code] 的设备会登录 [session] 的账号。没有这个代码（输错了或者过期了）时返回 false。
     *
     * 服务器关了快速连接时回的也是 401，这时返回 [ServerError.QUICK_CONNECT_DISABLED]，不是令牌失效。
     */
    suspend fun approveQuickConnect(session: Session, code: String): ServerResult<Boolean>

    /** 通知服务器注销这个会话，让令牌失效。网络不通时直接放弃，不抛异常。 */
    suspend fun logout(session: Session)
}

/** 一个地址上有没有要找的那台服务器。 */
sealed interface AddressCheck {
    /**
     * 是它，用 [address] 连接；原来的地址没写端口时，这里可能补上了默认端口。
     * [redirected]：服务器把原来的地址转到了 [address]，以后都该用它。
     */
    data class Found(val address: String, val redirected: Boolean = false) : AddressCheck

    /**
     * 是它，但服务器把这个地址转到了别的主机上的 [address]，多半是换了域名。检查时的回应谁都能伪造，
     * 用户同意之前不能改用，令牌也不能发过去。
     */
    data class Moved(val address: String) : AddressCheck

    /** 有回应，但不是它。把令牌发过去就泄露了。 */
    data object OtherServer : AddressCheck

    /** 连不上，或者 HTTPS 证书验证不了：请求发不出去。 */
    data object NoAnswer : AddressCheck
}

/** 调用服务器接口的结果。失败时只带界面需要的原因，不带异常。 */
sealed interface ServerResult<out T> {
    data class Success<T>(val value: T) : ServerResult<T>
    data class Failure(val error: ServerError) : ServerResult<Nothing>
}

/** 请求服务器失败的原因，界面按它显示提示。 */
enum class ServerError {
    /** 输入的不是合法地址。 */
    INVALID_ADDRESS,

    /** 连不上：地址写错、服务器没启动或网络不通。 */
    UNREACHABLE,

    /** HTTPS 证书无法验证。 */
    SECURE_CONNECTION_FAILED,

    /** 地址能访问，但不是支持的媒体服务器。 */
    NOT_A_SERVER,

    /** 服务器版本太旧，客户端不支持。 */
    UNSUPPORTED_VERSION,

    /** 用户名或密码错误。 */
    INVALID_CREDENTIALS,

    /** 服务器没有开启快速连接。 */
    QUICK_CONNECT_DISABLED,

    /** 登录已失效：令牌被撤销或过期，需要重新登录。 */
    SESSION_EXPIRED,

    /** 条目不存在，可能已经从服务器上删除。 */
    ITEM_NOT_FOUND,

    /** 服务器不允许这个用户转码播放。 */
    TRANSCODE_NOT_ALLOWED,

    /** 服务器转不出设备能播的格式，或者同时转码的数量到了上限。 */
    TRANSCODE_UNAVAILABLE,

    /** 服务器关闭了客户端上传日志。 */
    CLIENT_LOG_DISABLED,

    /** 这种服务器没有这项功能，比如 Emby 不能由客户端上传日志。 */
    NOT_SUPPORTED,

    /** 账号没有这项权限，服务器拒绝了（HTTP 403），比如没有“允许管理字幕”时搜索在线字幕。 */
    NOT_ALLOWED,

    /** 服务器没问题，是电视上存不下，多半是存储空间满了。 */
    NOT_SAVED,

    UNKNOWN,
    ;

    /** 多半是一时的问题（网络断了、服务器忙或者正在重启），过一会儿再请求可能就好了。 */
    val isTemporary: Boolean get() = this == UNREACHABLE || this == NOT_A_SERVER || this == UNKNOWN
}

/** 快速连接的进度。 */
sealed interface QuickConnectState {
    /** 等用户在另一台设备上输入这个代码。代码过期后会发出新代码。 */
    data class WaitingForApproval(val code: String) : QuickConnectState

    data class Authorized(val session: Session) : QuickConnectState

    data class Failed(val error: ServerError) : QuickConnectState
}
