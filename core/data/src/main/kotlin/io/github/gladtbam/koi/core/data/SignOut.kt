package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.sync.SettingsSync
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** 退出一个账号。 */
fun interface SignOut {
    suspend operator fun invoke(session: Session)
}

/**
 * 先让服务器作废令牌，再删掉会话。服务器连不上也照样退出，[ServerAuthenticator.logout] 自己有超时。
 *
 * 不留下搜过什么、在重看和不再追哪些剧、最近几次打开的时间、没报成的进度、哪些片子缺字体、量过哪些片子的响度，也不再同步设置；进度和收藏在服务器上，其他按账号记的设置重新登录后还能用。
 * 还有别的账号时改用排在最前面的（有 PIN 时先回到选账号），没有就回到登录流程。
 */
internal class DefaultSignOut @Inject constructor(
    private val sessions: SessionRepository,
    private val gate: AccountGate,
    private val authenticator: ServerAuthenticator,
    private val searchHistory: SearchHistoryRepository,
    private val stoppedReports: StoppedReports,
    private val fontRules: FontRulesRepository,
    private val rewatches: AccountLists<Rewatch>,
    private val droppedSeries: AccountLists<DroppedSeries>,
    private val libraryVisits: AccountLists<LibraryVisit>,
    private val playbackMemory: PlaybackMemoryRepository,
    private val seriesSounds: SeriesSoundsRepository,
    private val settingsSync: SettingsSync,
) : SignOut {

    /** 开始了就做完：等服务器时离开了那一页，令牌可能已经作废，会话却还留着，以后会当作令牌失效。 */
    override suspend fun invoke(session: Session) = withContext(NonCancellable) {
        authenticator.logout(session)
        searchHistory.clear(session.key)
        stoppedReports.clear(session.key)
        fontRules.clearMissing(session.key)
        rewatches.clear(session.key)
        droppedSeries.clear(session.key)
        libraryVisits.clear(session.key)
        playbackMemory.clearLoudness(session.key)
        seriesSounds.clear(session.key)
        val next = sessions.sessions.first().firstOrNull { it.key != session.key }?.key
        settingsSync.forget(session.key, isLast = next == null)
        // 会话一删，退出按钮所在的页面马上关闭，所以放在最后
        gate.leave(session.key, next)
    }
}
