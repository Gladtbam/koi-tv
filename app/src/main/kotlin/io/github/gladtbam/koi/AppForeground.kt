package io.github.gladtbam.koi

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * 数一数正在显示的页面：从没有变成有，是打开了 Koi（启动或者从后台切回来）；变回没有，是离开了 Koi。
 * 在 Koi 里换页面时新页面先显示、旧页面后隐藏，中间不会变成没有。
 */
internal class AppForeground(private val onChange: (visible: Boolean) -> Unit) : Application.ActivityLifecycleCallbacks {

    private var started = 0

    override fun onActivityStarted(activity: Activity) {
        started++
        if (started == 1) onChange(true)
    }

    override fun onActivityStopped(activity: Activity) {
        if (started == 0) return
        started--
        if (started == 0) onChange(false)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
