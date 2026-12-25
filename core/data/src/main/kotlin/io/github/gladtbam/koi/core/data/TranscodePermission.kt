package io.github.gladtbam.koi.core.data

import android.util.Log
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 账号让服务器转封装、转码视频、转码音频的权限（服务器用户设置里的那几项“允许…”）。
 *
 * 每次打开 Koi（启动或者从后台切回来）、登录、切换账号时读一次，存进会话（[Session.permissions]），
 * 播放页开始播放前就知道能不能请服务器转，不用边播边问。账号的头像、能不能用一起看、是不是管理员也在同一个回答里，一起存。
 */
@Singleton
class TranscodePermission internal constructor(
    private val sessionRepository: SessionRepository,
    private val readySession: ReadySession,
    private val playbackService: PlaybackService,
    private val log: (String) -> Unit,
) {

    @Inject
    constructor(sessionRepository: SessionRepository, readySession: ReadySession, playbackService: PlaybackService) :
        this(sessionRepository, readySession, playbackService, { Log.w(TAG, it) })

    /** 应用启动时调用。 */
    fun start(scope: CoroutineScope) {
        // 只是记下权限时不会再读
        scope.launch { readySession.whileVisible.collectLatest { it?.let { session -> refreshUntilRead(session) } } }
    }

    /** 只是这次没读到（比如电视刚唤醒、网络还没连上）时等一会儿再读，不然刚登录的账号要到下次打开 Koi 才有一起看的入口。 */
    private suspend fun refreshUntilRead(session: Session) {
        var pause = RETRY_MIN_MS
        while (refresh(session)?.isTemporary == true) {
            delay(pause)
            pause = (pause * 2).coerceAtMost(RETRY_MAX_MS)
        }
    }

    /** 从服务器读一次，存进会话。读不到时保留上次的结果，返回原因。 */
    suspend fun refresh(session: Session): ServerError? = when (val result = playbackService.account(session)) {
        is ServerResult.Success -> {
            sessionRepository.update(session.key) {
                it.copy(
                    permissions = result.value.permissions,
                    avatarPath = result.value.avatarPath,
                    syncPlay = result.value.syncPlay,
                    administrator = result.value.administrator,
                )
            }
            null
        }
        // 从来没读到时播放页当作都允许，服务器拒绝了再退回直接播放
        is ServerResult.Failure -> {
            log("读不到当前账号的转码权限：${result.error}")
            result.error
        }
    }

    /**
     * 服务器连流都不肯给（三项都没有）时记下，之后直接播放原文件；权限恢复后，下次启动或切换账号时会重新读到。
     * 管理字幕的权限和转码无关，照旧保留。
     */
    suspend fun denied(session: Session) = sessionRepository.update(session.key) {
        it.copy(permissions = PlaybackPermissions.NONE.copy(remoteSubtitles = it.permissions?.remoteSubtitles == true))
    }

    internal companion object {
        private const val TAG = "TranscodePermission"
        const val RETRY_MIN_MS = 5_000L
        const val RETRY_MAX_MS = 5 * 60_000L
    }
}
