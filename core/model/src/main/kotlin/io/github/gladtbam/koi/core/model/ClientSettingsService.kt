package io.github.gladtbam.koi.core.model

/**
 * Koi 存在服务器上、跟着账号走的设置。Jellyfin 和 Emby 都有给客户端存显示偏好的地方（`DisplayPreferences`），
 * 按用户和客户端分开，里面有一张键和值都是文字的表。
 */
interface ClientSettingsService {

    /** 读出整份。服务器上还没有时是空的，不算失败。 */
    suspend fun read(session: Session): ServerResult<ClientSettings>

    /**
     * 在刚读到的 [read] 上改 [changes] 里的键，写回整份：值为 null 的键去掉，没提到的都原样写回。
     * 服务器整份替换，从 [read] 到写完之间别的设备写的会被盖掉，由调用方发现和补上。
     */
    suspend fun save(session: Session, read: ClientSettings, changes: Map<String, String?>): ServerResult<Unit>
}

/** 从服务器读到的一份。[values] 是有值的键；[raw] 是服务器返回的原文，写回时用，只有写它的适配器看得懂。 */
class ClientSettings(val values: Map<String, String>, val raw: String)
