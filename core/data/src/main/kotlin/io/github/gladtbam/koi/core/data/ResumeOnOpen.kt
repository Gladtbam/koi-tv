package io.github.gladtbam.koi.core.data

import android.os.SystemClock
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 打开 Koi 时接着上次看的播放（[PlaybackSettings.resumeOnOpen]）：看了一半的从停下的地方接着，看完了的播下一集，
 * 哪个最近看过就播哪个。
 *
 * 启动、按返回键退出后又打开、离开半小时以上再回来，都算打开了 Koi，每次只接着播一次；回来时停在播放页的不算。
 * 都在主线程上用。
 */
@Singleton
class ResumeOnOpen internal constructor(
    private val sessions: SessionRepository,
    private val gate: AccountGate,
    private val settings: PlaybackSettingsRepository,
    private val library: MediaLibraryService,
    private val rewatches: Rewatches,
    private val nowMillis: () -> Long,
) {
    @Inject
    constructor(
        sessions: SessionRepository,
        gate: AccountGate,
        settings: PlaybackSettingsRepository,
        library: MediaLibraryService,
        rewatches: Rewatches,
    ) : this(sessions, gate, settings, library, rewatches, SystemClock::elapsedRealtime)

    /** 刚打开 Koi，还没接着播过。 */
    private var opened = false

    /** Koi 什么时候没有页面显示着的；启动后还没离开过时为 null。 */
    private var leftAt: Long? = null

    /** 新打开了 Koi 的主页面，不是恢复原来的。 */
    fun onOpened() {
        opened = true
    }

    /** Koi 有页面显示了：从桌面或别的应用过来。[main] 是主页面，不是播放页。 */
    fun onShown(main: Boolean) {
        val left = leftAt
        if (left == null || nowMillis() - left >= DefaultAccountGate.ASK_AGAIN_AFTER_MS) opened = main
    }

    fun onHidden() {
        leftAt = nowMillis()
    }

    /**
     * 刚打开 Koi 时要接着播的，已经进了账号 [account] 的首页时调用。没打开这个设置、没有可以接着看的、
     * 服务器太久没回应时为 null。中途取消的（离开了首页、要重新选谁在看）不算播过。
     */
    suspend fun next(account: String): PlaybackRequest? {
        if (!opened || !gate.isOpen(account)) return null
        val session = sessions.activeSession.first()?.takeIf { it.key == account } ?: return null
        val item = if (settings.settings.first().resumeOnOpen) withTimeoutOrNull(TIMEOUT_MS) { latest(session) } else null
        opened = false
        return item?.let { PlaybackRequest(itemId = it.id, startPositionMillis = it.resumePositionMillis ?: 0) }
    }

    private suspend fun latest(session: Session): MediaItem? = coroutineScope {
        val resume = async { library.resumeItems(session, LIMIT).orEmpty() }
        val nextUp = async { rewatches.nextUp(session, LIMIT).orEmpty() }
        val history = async { (library.watchHistory(session, 0, HISTORY_LIMIT) as? ServerResult.Success)?.value?.items.orEmpty() }
        mergeNextUp(resume.await(), nextUp.await(), history.await()).firstOrNull()
    }

    private fun ServerResult<List<MediaItem>>.orEmpty(): List<MediaItem> = (this as? ServerResult.Success)?.value.orEmpty()

    internal companion object {
        /** 等了这么久还没读到就不播了：用户多半已经在首页上挑了。 */
        const val TIMEOUT_MS = 8_000L
        const val LIMIT = 6
        const val HISTORY_LIMIT = 20
    }
}
