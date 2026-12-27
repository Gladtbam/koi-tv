package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 一次成功登录得到的会话：哪台服务器、哪个用户、用哪个令牌访问。 */
@Serializable
data class Session(
    val server: ServerInfo,
    val userId: String,
    val userName: String,
    val accessToken: String,
    /**
     * 账号让服务器转封装、转码的权限，登录、切换账号和启动 Koi 时从服务器读，见 core:data 的 TranscodePermission。
     * null 表示还没读到（刚登录、旧版本保存的会话、读的时候服务器出错），当作都允许。
     */
    val permissions: PlaybackPermissions? = null,
    /** 账号在服务器上设的头像，从服务器地址后面写起；没设或者还没读到时为 null。和 [permissions] 一起读。 */
    val avatarPath: String? = null,
    /** 账号能不能用一起看，和 [permissions] 一起读；还没读到时为 null，当作不能，入口先不显示。 */
    val syncPlay: SyncPlayAccess? = null,
    /** 是服务器的管理员，和 [permissions] 一起读；还没读到时当作不是，管理员的操作先不显示。 */
    val administrator: Boolean = false,
    /** 用户在这台电视上给账号起的名字，没起过时为 null。不告诉服务器，也不让别人看到，界面上用 [displayName]。 */
    val nickname: String? = null,
) {
    /** 同一台服务器上的同一个用户只保留一个会话。 */
    val key: String get() = "${server.id}/$userId"

    /** 界面上显示的名字。批准登录这种要说清是服务器上哪个用户的，用 [userName]。 */
    val displayName: String get() = nickname ?: userName

    val avatar: ItemImage? get() = avatarPath?.let { ItemImage(server.baseUrl.trimEnd('/') + it, blurHash = null) }

    // 令牌等同于密码，不能出现在日志和崩溃报告里
    override fun toString(): String =
        "Session(server=${server.id}, userId=$userId, userName=$userName, accessToken=***, permissions=$permissions)"
}
