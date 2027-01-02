package io.github.gladtbam.koi.feature.player

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.lifecycle.lifecycleScope
import coil3.SingletonImageLoader
import io.github.gladtbam.koi.core.data.ActivityOverrides
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.designsystem.PointerRoot
import io.github.gladtbam.koi.core.designsystem.hideSystemBars
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeSetting
import io.github.gladtbam.koi.core.designsystem.theme.savedPlayerThemeStyle
import io.github.gladtbam.koi.core.ui.InterfaceEffects
import io.github.gladtbam.koi.core.ui.ProvideInterfaceEffects
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import javax.inject.Inject
import kotlinx.coroutines.flow.map

/** 放视频的两个页面共用的：全屏、深色主题、腾出内存，断开耳机、关电视时通知，离开就结束播放。 */
abstract class VideoActivity internal constructor() : ComponentActivity() {

    @Inject
    lateinit var deviceTier: DeviceTier

    @Inject
    lateinit var playerFactory: KoiPlayerFactory

    @Inject
    lateinit var settings: PlaybackSettingsRepository

    private val soundLoss by lazy {
        SoundLossWatcher(this, lifecycleScope, playerFactory.soundOutputs, ::onSoundLost)
    }

    internal abstract fun onSoundLost(loss: SoundLoss)

    /** 结束播放，关掉这一页。 */
    internal abstract fun exit()

    // 设置里选的界面语言和界面大小，在创建页面之前换上
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ActivityOverrides.applyTo(this, newBase)
    }

    /** 在 `onCreate` 里调用。 */
    internal fun showVideoPage(content: @Composable () -> Unit) {
        hideSystemBars()
        // 把内存留给视频。还显示在浏览页上的图片不受影响，其余的回去后从存储里重新读
        if (deviceTier == DeviceTier.LOW) SingletonImageLoader.get(this).memoryCache?.clear()
        KoiThemeSetting.applyPlayerWindowBackground(this)
        val effects = settings.settings.map {
            InterfaceEffects(
                it.animations,
                it.backdropFollowsFocus,
                it.simpleInterface,
                it.strongFocus,
                screenMargin = it.screenMarginPercent,
            )
        }
        setContent {
            KoiTheme(style = savedPlayerThemeStyle()) {
                PointerRoot { ProvideInterfaceEffects(effects, content) }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onStart() {
        super.onStart()
        soundLoss.start()
    }

    /**
     * 离开播放页（按主页键、切到别的应用）就结束播放。
     * 低端盒子的硬件解码器很少，留在后台会占着它；进度会照常报告给服务器。
     */
    override fun onStop() {
        super.onStop()
        soundLoss.stop()
        if (!isChangingConfigurations) exit()
    }
}
