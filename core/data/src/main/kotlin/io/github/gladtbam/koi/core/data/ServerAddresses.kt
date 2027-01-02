package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ServerCertificate
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** 添加地址的结果。 */
sealed interface AddAddressResult {
    data object Added : AddAddressResult

    /** 列表里已经有这个地址。 */
    data object Duplicate : AddAddressResult

    /** 连上了，但是另一台服务器。 */
    data object OtherServer : AddAddressResult

    /** 是这台服务器，但被转到了别的主机上的 [address]。没有添加，用户看过以后可以添加它。 */
    data class Redirected(val address: String) : AddAddressResult

    /**
     * [unverifiedAddress] 不为 null 时可以不检查就添加：在家里常常连不上自己的外网地址，在外面连不上家里的
     * 局域网地址，或者那个地址上是别的设备。用之前总会核对服务器 ID，填错了也只是用不上。
     *
     * [certificate] 不为 null 时，是电视验证不了这张证书；用户信任它之后再添加一次。
     */
    data class Failed(
        val error: ServerError,
        val unverifiedAddress: String?,
        val certificate: ServerCertificate? = null,
    ) : AddAddressResult
}

/**
 * 同一台服务器的几个地址，比如家里用局域网的、在外面用外网的。
 *
 * 打开 Koi（启动或者从后台切回来）时按顺序试（自动用最快的地址时按 [addressesToTry]），用第一个连得上的，换地址不用重新登录：令牌是服务器给的，
 * 和地址无关。进首页之前先核对服务器 ID，免得在别的网络里把令牌发给碰巧用同一个局域网地址的设备；
 * 自己连服务器的后台功能要等核对完才开始，见 [ReadySession]。离开一会儿再切回来时，已经打开的页面不等核对。
 */
interface ServerAddresses {

    /** 应用启动时调用。 */
    fun start(scope: CoroutineScope)

    /** 有没有 Koi 的页面在显示。 */
    fun setForeground(visible: Boolean)

    /** 进入会话 [key] 之前选好地址，最多等几秒。只有一个地址或者刚刚选过时马上返回；[recheck] 为 true 时刚选过也再选一次。 */
    suspend fun prepare(key: String, recheck: Boolean = false)

    /** 连一下 [address]，是同一台服务器时加到列表最后。地址可以省略协议和端口。 */
    suspend fun add(server: ServerInfo, address: String): AddAddressResult

    /**
     * 修改地址列表（调整顺序、删掉几个或者加上没检查过的），再重新选一次。[transform] 拿到的是保存着的列表，
     * 不能返回空列表。
     */
    suspend fun update(server: ServerInfo, transform: (List<String>) -> List<String>)

    /** 核对的结果变了时发出，之后要重新问 [isChecked]。 */
    val checks: Flow<Any>

    /** [server] 现在的地址核对过了，可以带着令牌去连。只有一个地址的服务器不核对。 */
    fun isChecked(server: ServerInfo): Boolean

    /**
     * 不是正在用的服务器，发请求之前确认现在的地址上还是它。几个地址的看 [prepare] 的结果；
     * 只有一个地址的平时不核对，这里去问一次，问过就记着，离开 Koi 一会儿再回来重新问。
     */
    suspend fun confirm(server: ServerInfo): Boolean

    /** 现在去问一次，[server] 的地址上是不是它在回应，不看之前核对的结果。 */
    suspend fun answers(server: ServerInfo): Boolean

    /** 上次选的时候几个地址都用不了的服务器的 ID。只有一个地址的服务器不在里面。 */
    val unusable: StateFlow<Set<String>>

    /**
     * 换到了别的主机上（多半是换了域名）、又没有别的地址可用的服务器，键是服务器 ID。登录后的请求不跟着重定向去别的主机，
     * 不改用新地址就一直连不上；而重定向谁都能伪造，要用户看过新地址、同意了才能改，见 [follow]。
     */
    val moved: StateFlow<Map<String, MovedAddress>>

    /** 用户同意后把 [moved] 的旧地址换成新的。先确认那里就是 [server]，不是或者连不上时什么也不改，返回 false。 */
    suspend fun follow(server: ServerInfo, moved: MovedAddress): Boolean
}

/** 服务器把 [from] 转到了 [to]。 */
data class MovedAddress(val from: String, val to: String)

/** 会话里保存的服务器地址、MAC 地址，允不允许多连接加载、自动用最快的地址，以及各地址的网速。同一台服务器上的几个账号一起改。 */
internal interface ServerAddressStore {
    suspend fun updateAddresses(serverId: String, transform: (List<String>) -> List<String>)

    /** 改用列表里的 [stored]，它不在列表里时什么也不做。[address] 和它不同时（补上了端口）替换掉它。 */
    suspend fun useAddress(serverId: String, stored: String, address: String)

    suspend fun setMacAddress(serverId: String, macAddress: String?)

    suspend fun setParallelLoading(serverId: String, enabled: Boolean)

    suspend fun setFastestAddress(serverId: String, enabled: Boolean)

    /** 上次测的几个地址的网速，没测过时为 null。 */
    suspend fun addressSpeeds(serverId: String): MeasuredAddresses?

    suspend fun saveAddressSpeeds(serverId: String, speeds: MeasuredAddresses)

    /** 用户说过不再问要不要添加局域网地址。 */
    suspend fun isLanDeclined(serverId: String): Boolean

    suspend fun declineLan(serverId: String)

    /** 上次问要不要添加局域网地址的时候，没问过时为 null。 */
    suspend fun lanAsked(serverId: String): LanQuestionAsked?

    suspend fun rememberLanAsked(serverId: String, asked: LanQuestionAsked)
}
