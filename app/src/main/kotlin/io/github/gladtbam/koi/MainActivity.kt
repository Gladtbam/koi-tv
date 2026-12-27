package io.github.gladtbam.koi

import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalWindowInfo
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
import io.github.gladtbam.koi.core.ui.InterfaceEffects
import io.github.gladtbam.koi.core.ui.ProvideInterfaceEffects
import io.github.gladtbam.koi.core.ui.ProvideShownTitles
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

    // 设置里选的界面语言和界面大小，在创建页面之前换上
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ActivityOverrides.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) resumeOnOpen.onOpened()
        hideSystemBars()
        KoiThemeSetting.applyWindowBackground(this)
        val effects = settings.settings.map { InterfaceEffects(it.animations, it.backdropFollowsFocus) }
        setContent {
            val style = savedKoiThemeStyle()
            LaunchedEffect(style) { onThemeShown(style) }
            KoiTheme(style = style) {
                ProvideShownTitles(titleDisplay.display, seriesTitles.titles, seriesTitles::need) {
                    ProvideInterfaceEffects(effects) { PointerRoot { KoiApp() } }
                }
                RecreateOnScaleChange()
            }
        }
    }

    /** 页面以外的颜色也跟着主题换：窗口背景，还有下次启动时系统先显示的那一屏（更早的 Android 上只能是深色的）。 */
    private fun onThemeShown(style: KoiThemeStyle) {
        KoiThemeSetting.applyWindowBackground(this, style)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setSplashScreenTheme(if (style.isLight) R.style.Theme_Koi_Light else R.style.Theme_Koi)
        }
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
}
