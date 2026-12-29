package io.github.gladtbam.koi.core.data.boot

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class StartOnBootState {
    OFF,

    /** 打开了，但系统还没允许 Koi 自己显示页面，开机时打不开。 */
    NEEDS_PERMISSION,

    ON,
}

/**
 * 开机自动打开 Koi，默认关闭。
 *
 * 开关就是 [BootReceiver] 有没有启用，不另外保存：没打开时系统开机不会启动 Koi 的进程，不拖慢开机。
 * Android 10 起应用在后台时不能打开页面，要用户允许“显示在其他应用上层”才行。
 */
@Singleton
class StartOnBoot internal constructor(private val platform: StartOnBootPlatform) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(AndroidStartOnBootPlatform(context))

    private val _state = MutableStateFlow(read())
    val state: StateFlow<StartOnBootState> = _state.asStateFlow()

    fun set(enabled: Boolean) {
        platform.receiverEnabled = enabled
        refresh()
    }

    /** 从系统设置回来后重新看权限。 */
    fun refresh() {
        _state.value = read()
    }

    private fun read(): StartOnBootState = when {
        !platform.receiverEnabled -> StartOnBootState.OFF
        !platform.mayOpen -> StartOnBootState.NEEDS_PERMISSION
        else -> StartOnBootState.ON
    }

    companion object {
        /** 系统设置里允许“显示在其他应用上层”的页面；有的电视没有这一页，也有的不管包名、列出全部应用。 */
        fun permissionIntent(context: Context): Intent =
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", context.packageName, null))
    }
}

internal interface StartOnBootPlatform {
    var receiverEnabled: Boolean

    /** 系统允许 Koi 在后台打开页面。 */
    val mayOpen: Boolean
}

private class AndroidStartOnBootPlatform(private val context: Context) : StartOnBootPlatform {
    private val receiver = ComponentName(context, BootReceiver::class.java)

    override var receiverEnabled: Boolean
        get() = context.packageManager.getComponentEnabledSetting(receiver) ==
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        set(value) = context.packageManager.setComponentEnabledSetting(
            receiver,
            if (value) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            },
            PackageManager.DONT_KILL_APP,
        )

    override val mayOpen: Boolean get() = mayOpenFromBackground(context)
}

private fun mayOpenFromBackground(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || Settings.canDrawOverlays(context)

/** 开机后打开 Koi。清单里默认停用，由 [StartOnBoot] 启用。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!mayOpenFromBackground(context)) {
            Log.i("StartOnBoot", "没有“显示在其他应用上层”权限，开机不能打开")
            return
        }
        context.packageManager.getLeanbackLaunchIntentForPackage(context.packageName)?.let(context::startActivity)
    }
}
