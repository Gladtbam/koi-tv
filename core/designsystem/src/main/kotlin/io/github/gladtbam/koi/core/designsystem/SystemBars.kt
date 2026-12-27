package io.github.gladtbam.koi.core.designsystem

import android.app.Activity
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * 隐藏状态栏和导航栏。电视系统没有它们，但不少便宜盒子用的是平板系统，它们会一直显示在画面上。
 *
 * 创建页面时和窗口每次重新拿到焦点时都要调：弹出过别的窗口以后，旧系统会把它们显示回来。
 */
fun Activity.hideSystemBars() = window.hideSystemBars()

/** 见 [KoiDialog]：弹窗是单独的窗口，Android 10 及以前它一出现，状态栏和导航栏就回来了。 */
@Composable
internal fun HideSystemBarsInDialog() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    LaunchedEffect(window) { window.hideSystemBars() }
}

private fun Window.hideSystemBars() {
    WindowCompat.getInsetsController(this, decorView).run {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.systemBars())
    }
}
