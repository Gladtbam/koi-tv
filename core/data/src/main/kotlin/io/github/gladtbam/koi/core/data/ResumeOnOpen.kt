package io.github.gladtbam.koi.core.data

import android.os.SystemClock
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.RemoteControlService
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
 * 哪个最近看过就播哪个。同一个账号正在别的设备上看着它时不播，首页上有那台设备的卡片可以按。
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
    private val nextUp: NextUp,
    private val remote: RemoteControlService,
    private val nowMillis: () -> Long,
) {
    @Inject
    constructor(
        sessions: SessionRepository,
        gate: AccountGate,
        settings: PlaybackSettingsRepository,
        library: MediaLibraryService,
        nextUp: NextUp,
        remote: RemoteControlService,
    ) : this(sessions, gate, settings, library, nextUp, remote, SystemClock::elapsedRealtime)

    /** 刚打开 Koi，还没接着播过。 */
    private var opened = false

    /** 已经在问服务器接着播什么了。 */
    private var asking = false

    /** Koi 什么时候没有页面显示着的；启动后还没离开过时为 null。 */
    private var leftAt: Long? = null

    /** 新打开了 Koi 的主页面，不是恢复原来的。 */
    fun onOpened() {
        opened = true
        asking = false
    }

    /**
     * 主页面是系统恢复的：Koi 崩溃了，或者在后台时被系统结束了。[leftAt] 是它上次不再显示的时间
     * （[SystemClock.elapsedRealtime]），没有记下时为 null。离开得不久就不算重新打开。
     */
    fun onRestored(leftAt: Long?) {
        if (this.leftAt == null) this.leftAt = leftAt
    }

    /** Koi 有页面显示了：从桌面或别的应用过来。[main] 是主页面，不是播放页。 */
    fun onShown(main: Boolean) {
        val away = leftAt?.let { nowMillis() - it }
        when {
            !main -> if (away == null || away.isLong()) opened = false
            away != null && away.isLong() -> onOpened()
        }
    }

    /** 重启过电视时，记下的时间比现在还晚。 */
    private fun Long.isLong(): Boolean = this !in 0 until DefaultAccountGate.ASK_AGAIN_AFTER_MS

    /** 离开了首页，去播别的或者回了桌面。已经在问服务器的就不等了，不然回到首页时又会突然开始播。 */
    fun onLeftPage() {
        if (asking) opened = false
    }

    fun onHidden() {
        leftAt = nowMillis()
    }

    /**
     * 刚打开 Koi 时要接着播的，已经进了账号 [account] 的首页时调用。没打开这个设置、没有可以接着看的、
     * 服务器没回应时为 null。中途取消的（要重新选谁在看）不算播过，离开了页面的见 [onLeftPage]。
     */
    suspend fun next(account: String): PlaybackRequest? {
        if (!opened || !gate.isOpen(account)) return null
        val session = sessions.activeSession.first()?.takeIf { it.key == account } ?: return null
        asking = true
        val item = if (settings.settings.first().resumeOnOpen) {
            withTimeoutOrNull(TIMEOUT_MS) { latest(session) }
        } else {
            null
        }
        opened = false
        return item?.let { PlaybackRequest(itemId = it.id, startPositionMillis = it.resumePositionMillis ?: 0) }
    }

    private suspend fun latest(session: Session): MediaItem? = coroutineScope {
        val resume = async { (library.resumeItems(session, LIMIT) as? ServerResult.Success)?.value }
        val following = async { (nextUp.get(session, LIMIT) as? ServerResult.Success)?.value }
        val history = async { (library.watchHistory(session, 0, HISTORY_LIMIT) as? ServerResult.Success)?.value?.items }
        val elsewhere = async { remote.playingElsewhere(session) }
        // 少读到一样就可能播错，不如不播
        nextUp.merge(
            session,
            resume.await() ?: return@coroutineScope null,
            following.await() ?: return@coroutineScope null,
            history.await() ?: return@coroutineScope null,
        ).firstOrNull()?.takeIf { item ->
            // 在那边暂停了，多半是换到电视上来看
            when (val playing = elsewhere.await()) {
                is ServerResult.Success -> playing.value.none { it.itemId == item.id && !it.isPaused }
                // 有的服务器不让看别的设备，那就一直问不到
                is ServerResult.Failure -> !playing.error.isTemporary
            }
        }
    }

    internal companion object {
        /** 等了这么久还没读到就不播了：用户多半已经在首页上挑了。 */
        const val TIMEOUT_MS = 8_000L
        const val LIMIT = 6
        const val HISTORY_LIMIT = 20
    }
}
