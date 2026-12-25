package io.github.gladtbam.koi.core.model

/** 服务器上当前账号的信息。 */
data class AccountInfo(
    /**
     * 让服务器转封装、转码视频、转码音频的权限（管理员在用户设置里勾的那几项）。
     * 怎么用这三项判断见 [allowsServerStream]。
     */
    val permissions: PlaybackPermissions,
    /** 见 [Session.avatarPath]。 */
    val avatarPath: String?,
    /** 能不能用一起看。 */
    val syncPlay: SyncPlayAccess,
    /** 是服务器的管理员。 */
    val administrator: Boolean = false,
)
