package io.github.gladtbam.koi.feature.player

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import coil3.SingletonImageLoader
import dagger.hilt.android.AndroidEntryPoint
import io.github.gladtbam.koi.core.data.ActivityOverrides
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.SeriesOriginalTitles
import io.github.gladtbam.koi.core.data.TitleDisplaySetting
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.network.LocalNetworkState
import io.github.gladtbam.koi.core.data.remote.ServerDowntime
import io.github.gladtbam.koi.core.designsystem.PointerRoot
import io.github.gladtbam.koi.core.designsystem.hideSystemBars
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeSetting
import io.github.gladtbam.koi.core.designsystem.theme.savedPlayerThemeStyle
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.ui.InterfaceEffects
import io.github.gladtbam.koi.core.ui.LocalNetworkPrompt
import io.github.gladtbam.koi.core.ui.LocalReconnections
import io.github.gladtbam.koi.core.ui.LocalServerDown
import io.github.gladtbam.koi.core.ui.ProvideInterfaceEffects
import io.github.gladtbam.koi.core.ui.ProvideShownTitles
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import javax.inject.Inject
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** 独立的播放页。和浏览页分开，低档设备播放时放掉浏览页攒下的图片缓存。 */
@AndroidEntryPoint
class PlayerActivity : ComponentActivity() {

    @Inject
    lateinit var titleDisplay: TitleDisplaySetting

    @Inject
    lateinit var seriesTitles: SeriesOriginalTitles

    @Inject
    lateinit var deviceTier: DeviceTier

    @Inject
    lateinit var localNetwork: LocalNetworkAccess

    @Inject
    lateinit var playerFactory: KoiPlayerFactory

    @Inject
    lateinit var settings: PlaybackSettingsRepository

    @Inject
    lateinit var downtime: ServerDowntime

    private val displayModeSwitcher by lazy { DisplayModeSwitcher(this) }
    private val soundLoss by lazy {
        SoundLossWatcher(this, lifecycleScope, playerFactory.soundOutputs) { viewModel?.onSoundLost(it) }
    }

    /** 播放页显示出来后才有。 */
    private var viewModel: PlayerViewModel? = null

    // 设置里选的界面语言和界面大小，在创建页面之前换上
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ActivityOverrides.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val request = intent.getStringExtra(EXTRA_REQUEST)?.let(::decode)
        if (request == null) {
            finish()
            return
        }
        hideSystemBars()
        // 把内存留给视频。还显示在浏览页上的图片不受影响，其余的回去后从存储里重新读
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
                    val viewModel = hiltViewModel<PlayerViewModel, PlayerViewModel.Factory>(
                        creationCallback = { factory -> factory.create(request) },
                    )
                    // 换显示模式要用这个页面的窗口，在这里处理。换下一集时上一次还没换完的不再等
                    LaunchedEffect(viewModel) {
                        viewModel.displayModeRequest.filterNotNull().collectLatest { request ->
                            request.complete(displayModeSwitcher.switchFor(request.target))
                        }
                    }
                    DisposableEffect(viewModel) {
                        this@PlayerActivity.viewModel = viewModel
                        onDispose { this@PlayerActivity.viewModel = null }
                    }
                    ProvideShownTitles(titleDisplay.display, seriesTitles.titles, seriesTitles::need) {
                        ProvideInterfaceEffects(effects) {
                            val down by downtime.down.collectAsStateWithLifecycle()
                            val connections by downtime.connections.collectAsStateWithLifecycle()
                            CompositionLocalProvider(
                                LocalServerDown provides down,
                                LocalReconnections provides connections,
                            ) {
                                PlayerScreen(
                                    viewModel = viewModel,
                                    onExit = {
                                        // 先结束再关：关掉前的一小会儿里手机投来的，由应用另开一页来播
                                        viewModel.finishPlayback()
                                        finish()
                                    },
                                )
                            }
                        }
                    }
                    // 用手机传字幕、看截图要用局域网
                    val localNetworkState by localNetwork.state.collectAsStateWithLifecycle()
                    LocalNetworkPrompt(
                        asking = localNetworkState == LocalNetworkState.ASKING,
                        permission = LocalNetworkAccess.PERMISSION,
                        systemAsked = { localNetwork.systemAsked },
                        onSystemAsked = { localNetwork.systemAsked = true },
                        onAnswer = localNetwork::answer,
                        onResume = localNetwork::refresh,
                        mayLeave = false,
                    )
                }
            }
        }
    }

    /** 童锁在这里拦：播放页的控件只有获得焦点时才收得到按键，加载时一个都没有。 */
    // Activity 的公开方法，lint 误报：ComponentActivity 的父类给它的实现标了“只给 androidx 用”
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val key =
            KeyInput(event.keyCode, down = event.action == KeyEvent.ACTION_DOWN, event.repeatCount, event.isCanceled)
        return viewModel?.childLock?.onKey(key) == true || super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        viewModel?.childLock?.onTouch(down = event.actionMasked == MotionEvent.ACTION_DOWN) == true ||
            super.dispatchTouchEvent(event)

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
        if (isChangingConfigurations) return
        viewModel?.finishPlayback()
        finish()
    }

    private fun decode(json: String): PlaybackRequest? = try {
        Json.decodeFromString<PlaybackRequest>(json)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    companion object {
        private const val EXTRA_REQUEST = "io.github.gladtbam.koi.extra.PLAYBACK_REQUEST"

        fun intent(context: Context, request: PlaybackRequest): Intent = Intent(context, PlayerActivity::class.java)
            .putExtra(EXTRA_REQUEST, Json.encodeToString(request))
    }
}
