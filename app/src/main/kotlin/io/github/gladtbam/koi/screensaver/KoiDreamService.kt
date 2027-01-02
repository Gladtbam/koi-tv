package io.github.gladtbam.koi.screensaver

import android.service.dreams.DreamService
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dagger.hilt.android.AndroidEntryPoint
import io.github.gladtbam.koi.core.data.AppLanguageSetting
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.remote.RemoteControl
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.savedPlayerThemeStyle
import io.github.gladtbam.koi.core.ui.InterfaceEffects
import io.github.gladtbam.koi.core.ui.ProvideInterfaceEffects
import io.github.gladtbam.koi.feature.screensaver.Screensaver
import io.github.gladtbam.koi.feature.screensaver.ScreensaverSlides
import io.github.gladtbam.koi.player.engine.DeviceTier
import javax.inject.Inject
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 系统屏保：在电视的设置 → 设备偏好设置 → 屏保里选 Koi 后，电视空闲时轮流显示媒体库里的背景图。
 * 按任意键退出（不是可交互的屏保）。
 *
 * DreamService 不是 Activity，Compose 要的生命周期和状态保存在这里自己提供。
 */
@AndroidEntryPoint
class KoiDreamService :
    DreamService(),
    LifecycleOwner,
    SavedStateRegistryOwner {

    @Inject
    lateinit var slides: ScreensaverSlides

    @Inject
    lateinit var deviceTier: DeviceTier

    @Inject
    lateinit var settings: PlaybackSettingsRepository

    @Inject
    lateinit var remoteControl: RemoteControl

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        val effects = settings.settings.map { InterfaceEffects(screenMargin = it.screenMarginPercent) }
        // 设置里选了界面语言时，屏保的文字（类型、日期）也用它
        val view = ComposeView(AppLanguageSetting.localized(this)).apply {
            setViewTreeLifecycleOwner(this@KoiDreamService)
            setViewTreeSavedStateRegistryOwner(this@KoiDreamService)
            setContent {
                KoiTheme(style = savedPlayerThemeStyle()) {
                    ProvideInterfaceEffects(effects) {
                        Screensaver(slides = slides, animate = deviceTier != DeviceTier.LOW)
                    }
                }
            }
        }
        setContentView(view)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        // 刚要显示就退出时，可能已经销毁了
        if (lifecycleRegistry.currentState == Lifecycle.State.DESTROYED) return
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        // 在手机上按了什么也退出，和按遥控器一样
        lifecycleScope.launch { remoteControl.interfaceCommands.collect { wakeUp() } }
    }

    override fun onDreamingStopped() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        super.onDreamingStopped()
    }

    override fun onDestroy() {
        // 系统来不及先停下屏保时，在这里面才调用 onDreamingStopped，那时还不能是已经销毁的状态
        super.onDestroy()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    }
}
