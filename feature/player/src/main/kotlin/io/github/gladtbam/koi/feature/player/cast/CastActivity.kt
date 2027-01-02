package io.github.gladtbam.koi.feature.player.cast

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import coil3.SingletonImageLoader
import dagger.hilt.android.AndroidEntryPoint
import io.github.gladtbam.koi.core.data.ActivityOverrides
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.designsystem.PointerRoot
import io.github.gladtbam.koi.core.designsystem.hideSystemBars
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeSetting
import io.github.gladtbam.koi.core.designsystem.theme.savedPlayerThemeStyle
import io.github.gladtbam.koi.core.ui.InterfaceEffects
import io.github.gladtbam.koi.core.ui.ProvideInterfaceEffects
import io.github.gladtbam.koi.feature.player.SoundLossWatcher
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import javax.inject.Inject
import kotlinx.coroutines.flow.map

/** 播放手机投来的视频（DLNA）。播什么不在 Intent 里，见 [CastViewModel]。 */
@AndroidEntryPoint
class CastActivity : ComponentActivity() {

    @Inject
    lateinit var deviceTier: DeviceTier

    @Inject
    lateinit var playerFactory: KoiPlayerFactory

    @Inject
    lateinit var settings: PlaybackSettingsRepository

    private val viewModel: CastViewModel by viewModels()
    private val soundLoss by lazy {
        SoundLossWatcher(this, lifecycleScope, playerFactory.soundOutputs) { viewModel.onSoundLost(it) }
    }

    // 设置里选的界面语言和界面大小，在创建页面之前换上
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ActivityOverrides.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemBars()
        // 把内存留给视频，和普通播放页一样
        if (deviceTier == DeviceTier.LOW) SingletonImageLoader.get(this).memoryCache?.clear()
        KoiThemeSetting.applyPlayerWindowBackground(this)
        val effects =
            settings.settings.map {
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
                PointerRoot {
                    ProvideInterfaceEffects(effects) { CastPlayerScreen(viewModel = viewModel, onExit = ::exit) }
                }
            }
        }
    }

    /** 刚结束播放、这一页还没关掉时手机又投来一个：这一页已经用完了，换一个新的。 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!viewModel.uiState.value.finished) return
        finish()
        startActivity(intent(this))
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onStart() {
        super.onStart()
        soundLoss.start()
    }

    /** 离开这一页就结束播放，和普通播放页一样；手机上马上变成停止。 */
    override fun onStop() {
        super.onStop()
        soundLoss.stop()
        if (!isChangingConfigurations) exit()
    }

    private fun exit() {
        viewModel.leave()
        finish()
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, CastActivity::class.java)
    }
}
