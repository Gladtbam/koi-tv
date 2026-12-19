package io.github.gladtbam.koi

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import io.github.gladtbam.koi.core.data.remote.RemoteControl
import io.github.gladtbam.koi.feature.player.PlayerActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 把手机遥控接到应用上：有页面显示时才连接服务器；没有播放页时，播放指令打开播放页，消息弹出提示。
 */
internal class RemoteControlLauncher(
    private val application: Application,
    private val remoteControl: RemoteControl,
) : Application.ActivityLifecycleCallbacks {

    private var started = 0

    fun start(scope: CoroutineScope) {
        application.registerActivityLifecycleCallbacks(this)
        remoteControl.start(scope)
        // 打开页面、弹提示都在主线程上做
        scope.launch(Dispatchers.Main) {
            remoteControl.playRequests.collect { request ->
                application.startActivity(
                    PlayerActivity.intent(application, request).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
        scope.launch(Dispatchers.Main) {
            remoteControl.idleMessages.collect { message ->
                val text = listOfNotNull(message.header?.takeIf { it.isNotBlank() }, message.text).joinToString("\n")
                Toast.makeText(application, text, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onActivityStarted(activity: Activity) {
        started++
        remoteControl.setForeground(true)
    }

    override fun onActivityStopped(activity: Activity) {
        started = (started - 1).coerceAtLeast(0)
        if (started == 0) remoteControl.setForeground(false)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
