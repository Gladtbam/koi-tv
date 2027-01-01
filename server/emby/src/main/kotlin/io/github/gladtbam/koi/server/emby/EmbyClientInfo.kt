package io.github.gladtbam.koi.server.emby

import android.content.Context
import android.util.Log
import io.github.gladtbam.koi.core.model.DeviceName
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Koi 在 Emby 上的身份。服务器把令牌和设备 ID 绑在一起，所以设备 ID 存在本机、一直不变，
 * 放在不参与备份的目录里，免得恢复到另一台设备上后两台设备共用一个 ID。
 */
class EmbyClientInfo(
    val clientName: String,
    val clientVersion: String,
    val deviceId: String,
    /** 用户可能在设置里改，每个请求都带上现在的，服务器跟着改。 */
    private val name: DeviceName,
) {
    val deviceName: String get() = name.current()

    companion object {
        private const val TAG = "EmbyClientInfo"
        private const val DEVICE_ID_FILE = "emby-device-id"

        fun create(
            context: Context,
            clientName: String,
            clientVersion: String,
            deviceName: DeviceName,
        ): EmbyClientInfo {
            val deviceId = deviceId(File(context.noBackupFilesDir, DEVICE_ID_FILE))
            return EmbyClientInfo(clientName, clientVersion, deviceId, deviceName)
        }

        /** 存在 [file] 里的设备 ID，没有时新生成一个存进去。读不出、存不下时（多半是存储空间满了）这次先用新的，不能打不开 Koi。 */
        internal fun deviceId(file: File): String {
            val new = UUID.randomUUID().toString().replace("-", "")
            return try {
                file.takeIf { it.exists() }?.readText()?.trim()?.ifEmpty { null } ?: new.also(file::writeText)
            } catch (e: IOException) {
                Log.w(TAG, "设备 ID 没存下", e)
                new
            }
        }
    }
}
