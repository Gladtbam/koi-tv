package io.github.gladtbam.koi.feature.player

import android.graphics.Bitmap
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** 播放页的截图：截下来存好，在局域网网页上给手机看。 */
class PlayerScreenshots internal constructor(
    private val scope: CoroutineScope,
    private val screenshots: Screenshots,
    server: ScreenshotServer,
    private val tier: DeviceTier,
    localNetwork: LocalNetworkAccess,
    private val notify: (PlayerNotice) -> Unit,
) : ScreenshotActions {
    class Factory @Inject constructor(
        private val screenshots: Screenshots,
        private val server: ScreenshotServer,
        private val tier: DeviceTier,
        private val localNetwork: LocalNetworkAccess,
    ) {
        fun create(scope: CoroutineScope, notify: (PlayerNotice) -> Unit) =
            PlayerScreenshots(scope, screenshots, server, tier, localNetwork, notify)
    }

    private val page = LanPageController(server, localNetwork, scope)

    /** 网页只在“在手机上查看截图”面板显示时开着。 */
    val pageState: StateFlow<LanPageState> = page.state

    /** 存着几张。 */
    val count: StateFlow<Int> = screenshots.count

    private var job: Job? = null

    init {
        scope.launch { screenshots.removeOld() }
    }

    override fun take(source: FrameSource) {
        if (job?.isActive == true) return
        job = scope.launch {
            notify(
                when (val captured = source.capture(maxPixels(tier))) {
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
