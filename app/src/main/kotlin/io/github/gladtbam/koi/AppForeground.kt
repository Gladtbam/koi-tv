package io.github.gladtbam.koi

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * 数一数正在显示的页面：从没有变成有，是打开了 Koi（启动或者从后台切回来）；变回没有，是离开了 Koi。
 * 在 Koi 里换页面时新页面先显示、旧页面后隐藏，中间不会变成没有。
 *
 * Android 11 起系统把屏保放在应用里的一个页面（DreamActivity）中显示。[countDream] 为 false 时 Koi 的屏保不算打开了
 * Koi：不然选了 Koi 屏保的电视放着不管，永远算不上离开，账号不会重新上锁。
 *
 * [only] 不为 null 时只看这一种页面，别的页面盖住它也算离开。
 */
internal class AppForeground(
    private val countDream: Boolean,
    private val only: Class<out Activity>? = null,
    private val onChange: (visible: Boolean, activity: Activity) -> Unit,
) : Application.ActivityLifecycleCallbacks {

    /** 不管是哪个页面。 */
    constructor(countDream: Boolean, only: Class<out Activity>? = null, onChange: (visible: Boolean) -> Unit) :
        this(countDream, only, { visible, _ -> onChange(visible) })

    private var started = 0

    /** 系统的隐藏类，只能按名字认。 */
    private val Activity.isDream: Boolean get() = javaClass.name.startsWith("android.service.dreams.")

    private fun isIgnored(activity: Activity): Boolean =
        (activity.isDream && !countDream) || (only != null && !only.isInstance(activity))

    override fun onActivityStarted(activity: Activity) {
        if (isIgnored(activity)) return
        started++
        if (started == 1) onChange(true, activity)
    }

    override fun onActivityStopped(activity: Activity) {
        if (isIgnored(activity) || started == 0) return
        started--
        if (started == 0) onChange(false, activity)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
