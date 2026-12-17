package io.github.gladtbam.koi.server.jellyfin

import android.content.Context
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo

/** 创建 Jellyfin SDK 实例。整个应用只需要一个。 */
object KoiJellyfin {
    const val CLIENT_NAME = "Koi"

    fun create(context: Context, appVersion: String): Jellyfin = createJellyfin {
        clientInfo = ClientInfo(name = CLIENT_NAME, version = appVersion)
        // 传入 Context 后，SDK 会自动生成设备名和设备 ID
        this.context = context.applicationContext
    }
}
