package io.github.gladtbam.koi.feature.player

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import dagger.hilt.android.AndroidEntryPoint
import io.github.gladtbam.koi.core.data.AppLanguageSetting
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeSetting
import io.github.gladtbam.koi.core.designsystem.theme.savedKoiThemeStyle
import io.github.gladtbam.koi.core.model.PlaybackRequest
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * 独立的播放页。和浏览页分开，播放时浏览页可以释放图片缓存。
 */
@AndroidEntryPoint
class PlayerActivity : ComponentActivity() {

    private val displayModeSwitcher by lazy { DisplayModeSwitcher(this) }

    // 设置里选了界面语言时，在创建页面之前换掉语言
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        AppLanguageSetting.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val request = intent.getStringExtra(EXTRA_REQUEST)?.let(::decode)
        if (request == null) {
            finish()
            return
        }
        KoiThemeSetting.applyWindowBackground(this)
        setContent {
            KoiTheme(style = savedKoiThemeStyle()) {
                val viewModel = hiltViewModel<PlayerViewModel, PlayerViewModel.Factory>(
                    creationCallback = { factory -> factory.create(request) },
                )
                // 换刷新率要用这个页面的窗口，在这里处理。换下一集时上一次还没换完的不再等
                LaunchedEffect(viewModel) {
                    viewModel.displayModeRequest.filterNotNull().collectLatest { request ->
                        request.complete(displayModeSwitcher.switchFor(request.frameRate))
                    }
                }
                PlayerScreen(viewModel = viewModel, onExit = ::finish)
            }
        }
    }

    /**
     * 离开播放页（按主页键、切到别的应用）就结束播放。
     * 低端盒子的硬件解码器很少，留在后台会占着它；进度会照常报告给服务器。
     */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    private fun decode(json: String): PlaybackRequest? =
        try {
            Json.decodeFromString<PlaybackRequest>(json)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    companion object {
        private const val EXTRA_REQUEST = "io.github.gladtbam.koi.extra.PLAYBACK_REQUEST"

        fun intent(context: Context, request: PlaybackRequest): Intent =
            Intent(context, PlayerActivity::class.java)
                .putExtra(EXTRA_REQUEST, Json.encodeToString(request))
    }
}
