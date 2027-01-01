package io.github.gladtbam.koi.core.data

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.model.DeviceName
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 用户给这台电视起的名字。只说这台电视，所以不导出，也不和别的电视同步。 */
interface DeviceNameSetting : DeviceName {
    /** 没起时为 null，用电视系统里的名字。 */
    val custom: StateFlow<String?>

    /** 电视系统里的名字，每次都重新读：用户可能在系统设置里改了。 */
    val system: String

    /** 空的就恢复成系统里的名字。 */
    fun set(name: String)

    override fun current(): String = custom.value ?: system
}

@Singleton
internal class PreferencesDeviceName @Inject constructor(@param:ApplicationContext private val context: Context) :
    DeviceNameSetting {

    private val prefs = context.getSharedPreferences("koi_device", Context.MODE_PRIVATE)

    override val custom = MutableStateFlow(prefs.getString(KEY, null))

    /** 每个请求都带着名字，不能每次都去问系统。 */
    @Volatile
    private var lastSystem: String? = null

    override val system: String
        get() = (
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.trim()
                ?.ifEmpty { null } ?: Build.MODEL
            ).also { lastSystem = it }

    override fun current(): String = custom.value ?: lastSystem ?: system

    override fun set(name: String) {
        val own = name.trim().ifEmpty { null }
        prefs.edit { putString(KEY, own) }
        custom.value = own
    }

    private companion object {
        const val KEY = "name"
    }
}
