package io.github.gladtbam.koi.feature.player

import android.graphics.Bitmap
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.lan.LanPageController
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.screenshots.ScreenshotServer
import io.github.gladtbam.koi.core.data.screenshots.Screenshots
import io.github.gladtbam.koi.player.engine.DeviceTier
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 截图存着几张，给手机看的网页开好没有，截图带不带字幕。网页只在“在手机上查看截图”面板显示时开着。 */
data class ScreenshotsState(
    val count: Int = 0,
    val page: LanPageState = LanPageState.Starting,
    val withSubtitles: Boolean = true,
)

/** 播放页的截图：截下来存好，在局域网网页上给手机看。 */
class PlayerScreenshots internal constructor(
    private val scope: CoroutineScope,
    private val screenshots: Screenshots,
    server: ScreenshotServer,
    private val tier: DeviceTier,
    localNetwork: LocalNetworkAccess,
    private val settings: PlaybackSettingsRepository,
    private val notify: (PlayerNotice) -> Unit,
) : ScreenshotActions {
    class Factory @Inject constructor(
        private val screenshots: Screenshots,
        private val server: ScreenshotServer,
        private val tier: DeviceTier,
        private val localNetwork: LocalNetworkAccess,
        private val settings: PlaybackSettingsRepository,
    ) {
        fun create(scope: CoroutineScope, notify: (PlayerNotice) -> Unit) =
            PlayerScreenshots(scope, screenshots, server, tier, localNetwork, settings, notify)
    }

    private val page = LanPageController(server, localNetwork, scope)

    val state: StateFlow<ScreenshotsState> = combine(screenshots.count, page.state, settings.settings) {
            count,
            page,
            settings,
        ->
        ScreenshotsState(count, page, settings.screenshotSubtitles)
    }.stateIn(scope, SharingStarted.WhileSubscribed(), ScreenshotsState())

    private var job: Job? = null

    init {
        scope.launch { screenshots.removeOld() }
    }

    override fun take(source: FrameSource, subtitles: Boolean) {
        if (job?.isActive == true) return
        job = scope.launch {
            notify(
                when (val captured = source.capture(maxPixels(tier), subtitles && withSubtitles())) {
                    is Captured.Picture -> if (save(captured.bitmap)) {
                        PlayerNotice.SCREENSHOT_SAVED
                    } else {
                        PlayerNotice.SCREENSHOT_FAILED
                    }
                    Captured.Refused -> PlayerNotice.SCREENSHOT_REFUSED
                    Captured.OutOfMemory -> PlayerNotice.SCREENSHOT_FAILED
                },
            )
        }
    }

    private suspend fun withSubtitles() = settings.settings.first().screenshotSubtitles

    override fun setWithSubtitles(subtitles: Boolean) {
        scope.launch { settings.update { it.copy(screenshotSubtitles = subtitles) } }
    }

    private suspend fun save(bitmap: Bitmap): Boolean = try {
        screenshots.save { output ->
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)) throw IOException("压缩不了")
        }
    } finally {
        bitmap.recycle()
    }

    override fun openPage() = page.start()

    override fun closePage() = page.stop()

    internal companion object {
        /** 字幕的边缘清楚，比 PNG 小得多、也快得多。 */
        const val JPEG_QUALITY = 95

        /** 每个像素 4 字节，画面放大、字幕在黑边里时要同时开两张：1080p 各 8 MB，4K 各 33 MB。 */
        fun maxPixels(tier: DeviceTier): Int = when (tier) {
            DeviceTier.HIGH -> 3840 * 2160
            DeviceTier.MID -> 2560 * 1440
            DeviceTier.LOW -> 1920 * 1080
        }
    }
}
