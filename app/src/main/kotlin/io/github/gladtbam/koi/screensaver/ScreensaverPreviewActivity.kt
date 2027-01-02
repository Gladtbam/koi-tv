package io.github.gladtbam.koi.screensaver

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dagger.hilt.android.AndroidEntryPoint
import io.github.gladtbam.koi.core.data.ActivityOverrides
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.designsystem.ReceiveRemoteInput
import io.github.gladtbam.koi.core.designsystem.hideSystemBars
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.savedPlayerThemeStyle
import io.github.gladtbam.koi.core.ui.InterfaceEffects
import io.github.gladtbam.koi.core.ui.ProvideInterfaceEffects
import io.github.gladtbam.koi.feature.screensaver.Screensaver
import io.github.gladtbam.koi.feature.screensaver.ScreensaverSlides
import io.github.gladtbam.koi.player.engine.DeviceTier
import javax.inject.Inject
import kotlinx.coroutines.flow.map

/** 设置里预览屏保：和系统屏保一样的画面，按任意键退出。 */
@AndroidEntryPoint
class ScreensaverPreviewActivity : ComponentActivity() {

    @Inject
    lateinit var slides: ScreensaverSlides

    @Inject
    lateinit var deviceTier: DeviceTier

    @Inject
    lateinit var settings: PlaybackSettingsRepository

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ActivityOverrides.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemBars()
        val effects = settings.settings.map { InterfaceEffects(screenMargin = it.screenMarginPercent) }
        setContent {
            KoiTheme(style = savedPlayerThemeStyle()) {
                ReceiveRemoteInput()
                ProvideInterfaceEffects(effects) {
                    Screensaver(slides = slides, animate = deviceTier != DeviceTier.LOW)
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    // 和系统屏保一样，按什么键都退出（画面里没有能获得焦点的东西，按键都会到这里）。
    // 按下时就接住，松开时再关，免得松开的按键落到设置页上
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = true

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        finish()
        return true
    }

    // 点一下、动一下触摸屏也退出，同样等松开
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) finish()
        return true
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, ScreensaverPreviewActivity::class.java)
    }
}
