package io.github.gladtbam.koi.core.data

import android.util.Log
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 账号让服务器转封装、转码视频、转码音频的权限（服务器用户设置里的那几项“允许…”）。
 *
 * 每次打开 Koi（启动或者从后台切回来）、登录、切换账号时读一次，存进会话（[Session.permissions]），
 * 播放页开始播放前就知道能不能请服务器转，不用边播边问。
 */
@Singleton
class TranscodePermission internal constructor(
    private val sessionRepository: SessionRepository,
    private val playbackService: PlaybackService,
    private val log: (String) -> Unit,
) {

    @Inject
    constructor(sessionRepository: SessionRepository, playbackService: PlaybackService) :
        this(sessionRepository, playbackService, { Log.w(TAG, it) })

    private var visible = false

    /** 打开过几次 Koi：启动算一次，每次从后台切回来再加一次。 */
    private val opens = MutableStateFlow(0)

    /** 有没有 Koi 的页面在显示。在主线程上调用。 */
    fun setForeground(visible: Boolean) {
        if (visible && !this.visible) opens.update { it + 1 }
        this.visible = visible
    }

    /** 应用启动时调用。 */
    fun start(scope: CoroutineScope) {
        scope.launch {
            // 重新登录同一个账号时令牌会变，也读一次；只是记下权限时不会再读
            val account = sessionRepository.activeSession.distinctUntilChangedBy(::identity)
            combine(account, opens) { session, opened -> session?.takeIf { opened > 0 }?.let { it to opened } }
                .distinctUntilChangedBy { it?.let { (session, opened) -> identity(session) to opened } }
                .collectLatest { it?.let { (session, _) -> refresh(session) } }
        }
    }

    /** 从服务器读一次，存进会话。读不到时保留上次的结果。 */
    suspend fun refresh(session: Session) {
        when (val result = playbackService.playbackPermissions(session)) {
            is ServerResult.Success -> sessionRepository.setPermissions(session.key, result.value)
            // 从来没读到时播放页当作都允许，服务器拒绝了再退回直接播放
            is ServerResult.Failure -> log("读不到当前账号的转码权限：${result.error}")
        }
    }

    /**
     * 服务器连流都不肯给（三项都没有）时记下，之后直接播放原文件；权限恢复后，下次启动或切换账号时会重新读到。
     * 管理字幕的权限和转码无关，照旧保留。
     */
    suspend fun denied(session: Session) = sessionRepository.setPermissions(
        session.key,
        PlaybackPermissions.NONE.copy(remoteSubtitles = session.permissions?.remoteSubtitles == true),
    )

    private companion object {
        const val TAG = "TranscodePermission"

        fun identity(session: Session?) = session?.let { it.key to it.accessToken }
    }
}
