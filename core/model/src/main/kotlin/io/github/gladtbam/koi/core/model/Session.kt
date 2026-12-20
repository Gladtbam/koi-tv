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
) {
    /** 同一台服务器上的同一个用户只保留一个会话。 */
    val key: String get() = "${server.id}/$userId"

    // 令牌等同于密码，不能出现在日志和崩溃报告里
    override fun toString(): String =
        "Session(server=${server.id}, userId=$userId, userName=$userName, accessToken=***, permissions=$permissions)"
}
