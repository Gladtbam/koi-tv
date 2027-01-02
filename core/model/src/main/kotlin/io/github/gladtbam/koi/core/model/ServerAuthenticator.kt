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

/** 请求到的内容；失败时为 null。 */
fun <T> ServerResult<T>.orNull(): T? = (this as? ServerResult.Success)?.value

/** 失败的原因；成功时为 null。 */
val ServerResult<*>.errorOrNull: ServerError? get() = (this as? ServerResult.Failure)?.error

/** 请求到的内容；失败时用 [onFailure] 的，多半是直接返回这次失败。 */
inline fun <T> ServerResult<T>.getOrElse(onFailure: (ServerResult.Failure) -> T): T = when (this) {
    is ServerResult.Success -> value
    is ServerResult.Failure -> onFailure(this)
}

/** 换成 [transform] 出来的内容；失败时还是那个失败。 */
inline fun <T, R> ServerResult<T>.map(transform: (T) -> R): ServerResult<R> =
    ServerResult.Success(transform(getOrElse { return it }))

/** 请求服务器失败的原因，界面按它显示提示。 */
enum class ServerError {
    /** 输入的不是合法地址。 */
    INVALID_ADDRESS,

    /** 连不上，看不出原因。看得出时用下面几个；只关心连没连上的看 [isUnreachable]。 */
    UNREACHABLE,

    /** 找不到地址里的域名。 */
    HOST_NOT_FOUND,

    /** 那台设备在，但端口上没有服务。 */
    CONNECTION_REFUSED,

    /** 一直等不到回应：没开机、网络不通或者被防火墙拦下。 */
    NO_RESPONSE,

    /** 连不上用户填的代理，或者代理没能接通服务器。 */
    PROXY_FAILED,

    /** 服务器前面的反向代理有回应，后面的服务器没有。 */
    SERVER_DOWN,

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
    val isTemporary: Boolean get() = isUnreachable || this == NOT_A_SERVER || this == UNKNOWN

    /** 没有连上服务器，不管是什么原因。 */
    val isUnreachable: Boolean
        get() = when (this) {
            UNREACHABLE, HOST_NOT_FOUND, CONNECTION_REFUSED, NO_RESPONSE, PROXY_FAILED, SERVER_DOWN -> true
            else -> false
        }

    companion object {
        /**
         * 几个候选地址都不行时，挑最能说明问题的原因：真的连上了的地址给出的（版本太旧、不是服务器）比“连不上”有用；
         * 都连不上时，走得最远的那个最接近用户要找的。
         */
        fun mostUseful(errors: Collection<ServerError>): ServerError =
            BY_USEFULNESS.firstOrNull { it in errors } ?: UNREACHABLE

        private val BY_USEFULNESS = listOf(
            UNSUPPORTED_VERSION,
            NOT_A_SERVER,
            // 写明 http:// 的地址也会用 https 试，那边一定是证书错误：反向代理说服务器没有回应的更有用
            SERVER_DOWN,
            SECURE_CONNECTION_FAILED,
            PROXY_FAILED,
            CONNECTION_REFUSED,
            HOST_NOT_FOUND,
            NO_RESPONSE,
            UNREACHABLE,
            UNKNOWN,
        )
    }
}

/** 快速连接的进度。 */
sealed interface QuickConnectState {
    /** 等用户在另一台设备上输入这个代码。代码过期后会发出新代码。 */
    data class WaitingForApproval(val code: String) : QuickConnectState

    data class Authorized(val session: Session) : QuickConnectState

    data class Failed(val error: ServerError) : QuickConnectState
}
