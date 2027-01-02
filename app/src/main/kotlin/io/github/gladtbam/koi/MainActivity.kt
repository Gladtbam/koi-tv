package io.github.gladtbam.koi

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalWindowInfo
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import io.github.gladtbam.koi.core.data.ActivityOverrides
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.ResumeOnOpen
import io.github.gladtbam.koi.core.data.SeriesOriginalTitles
import io.github.gladtbam.koi.core.data.TitleDisplaySetting
import io.github.gladtbam.koi.core.data.UiScaleSetting
import io.github.gladtbam.koi.core.designsystem.PointerRoot
import io.github.gladtbam.koi.core.designsystem.hideSystemBars
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeSetting
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeStyle
import io.github.gladtbam.koi.core.designsystem.theme.savedKoiThemeStyle
import io.github.gladtbam.koi.core.ui.HeldScrolling
import io.github.gladtbam.koi.core.ui.InterfaceEffects
import io.github.gladtbam.koi.core.ui.LocalLongBack
import io.github.gladtbam.koi.core.ui.LongBack
import io.github.gladtbam.koi.core.ui.ProvideHeldScrolling
import io.github.gladtbam.koi.core.ui.ProvideInterfaceEffects
import io.github.gladtbam.koi.core.ui.ProvideShownTitles
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import io.github.gladtbam.koi.ui.KoiApp
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var uiScale: UiScaleSetting

    @Inject
    lateinit var titleDisplay: TitleDisplaySetting

    @Inject
    lateinit var seriesTitles: SeriesOriginalTitles

    @Inject
    lateinit var resumeOnOpen: ResumeOnOpen

    @Inject
    lateinit var settings: PlaybackSettingsRepository

    @Inject
    lateinit var playerFactory: Lazy<KoiPlayerFactory>

    private val heldScrolling = HeldScrolling()
    private val longBack = LongBack()

    /** 又从桌面打开时多出来的一个，见 [onCreate]。 */
    private var extra = false

    // 设置里选的界面语言和界面大小，在创建页面之前换上
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ActivityOverrides.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Koi 已经开着，又从桌面打开：打开的方式和上次不同时（开机自动打开的、更新后在系统界面上打开的），
        // 系统不回到原来的页面，而是在上面再开一个
        if (savedInstanceState == null && !isTaskRoot && intent.action == Intent.ACTION_MAIN) {
            extra = true
            finish()
            return
        }
        if (savedInstanceState == null) {
            resumeOnOpen.onOpened()
        } else {
            resumeOnOpen.onRestored(savedInstanceState.getLong(LEFT_AT).takeIf { it > 0 })
        }
        hideSystemBars()
        KoiThemeSetting.applyWindowBackground(this)
        val effects =
            settings.settings.map {
                InterfaceEffects(
                    it.animations,
                    it.backdropFollowsFocus,
                    it.simpleInterface,
                    it.strongFocus,
                    it.headerClock,
                    it.posterColors,
                    it.posterRatings,
                    it.screenMarginPercent,
                    it.keySounds,
                )
            }
        setContent {
            val style = savedKoiThemeStyle()
            LaunchedEffect(style) { onThemeShown(style) }
            KoiTheme(style = style) {
                ProvideShownTitles(titleDisplay.display, seriesTitles.titles, seriesTitles::need) {
                    ProvideInterfaceEffects(effects) {
                        ProvideHeldScrolling(heldScrolling) {
                            CompositionLocalProvider(LocalLongBack provides longBack) { PointerRoot { KoiApp() } }
                        }
                    }
                }
                RecreateOnScaleChange()
            }
        }
    }

    // 播放时选的输出设备用到退出 Koi 为止：系统会留着进程，下次打开不能还是它
    override fun onDestroy() {
        if (isFinishing && !extra) playerFactory.get().soundOutputs.choose(null)
        super.onDestroy()
    }

    /** Koi 被系统结束后，靠它知道离开了多久。 */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(LEFT_AT, SystemClock.elapsedRealtime())
    }

    /** 页面以外的颜色也跟着主题换：窗口背景，还有下次启动时系统先显示的那一屏（更早的 Android 上只能是深色的）。 */
    private fun onThemeShown(style: KoiThemeStyle) {
        KoiThemeSetting.applyWindowBackground(this, style)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setSplashScreenTheme(if (style.isLight) R.style.Theme_Koi_Light else R.style.Theme_Koi)
        }
    }

    // Activity 的公开方法，androidx 只是在自己的类里标了限制
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val dropped = heldScrolling.onKey(event.keyCode, down, event.repeatCount) ||
            longBack.onKey(event.keyCode, down, event.repeatCount)
        return dropped || super.dispatchKeyEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** 改了界面大小（在设置里选，或者导入设置文件），重建页面才换成新的大小；返回栈和焦点都会恢复。 */
    @Composable
    private fun RecreateOnScaleChange() {
        val windowInfo = LocalWindowInfo.current
        LaunchedEffect(windowInfo) {
            val applied = uiScale.scale.value
            uiScale.scale.first { it != applied }
            // 等选大小的面板关掉、页面重新拿到窗口焦点再重建，不然新页面拿不到按键
            snapshotFlow { windowInfo.isWindowFocused }.first { it }
            recreate()
        }
    }

    private companion object {
        const val LEFT_AT = "left_at"
    }
}
