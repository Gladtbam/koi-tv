package io.github.gladtbam.koi.core.data.remote

import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.RemoteCommand
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.toPlaybackRequest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 手机遥控 Koi。Koi 在前台、有登录的账号时连着服务器接收指令；退到后台一会儿后断开，
 * 这时手机上就看不到 Koi 了（后台的应用不能自己打开播放页）。
 *
 * 有播放页时，所有指令都交给它（[playerCommands]）。没有播放页时，播放指令由应用打开播放页（[playRequests]），
 * 消息由应用弹出提示（[idleMessages]），暂停、跳转这些没有东西可控制，忽略。
 */
@Singleton
class RemoteControl @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val service: RemoteControlService,
) {
    private val foreground = MutableStateFlow(false)
    private val attachedPlayers = MutableStateFlow(0)
    private val toPlayer = MutableSharedFlow<RemoteCommand>(extraBufferCapacity = BUFFER)
    private val _playRequests = MutableSharedFlow<PlaybackRequest>(extraBufferCapacity = BUFFER)
    private val _idleMessages = MutableSharedFlow<RemoteCommand.DisplayMessage>(extraBufferCapacity = BUFFER)

    /** 没有播放页时收到的播放指令，应用据此打开播放页。 */
    val playRequests: SharedFlow<PlaybackRequest> = _playRequests.asSharedFlow()

    /** 没有播放页时收到的消息，应用弹出提示。 */
    val idleMessages: SharedFlow<RemoteCommand.DisplayMessage> = _idleMessages.asSharedFlow()

    /** 应用有页面显示着时为 true。 */
    fun setForeground(value: Boolean) {
        foreground.value = value
    }

    /** 播放页收集它来接收指令；收集期间算作有播放页。 */
    fun playerCommands(): Flow<RemoteCommand> = toPlayer
        .onSubscription { attachedPlayers.update { it + 1 } }
        .onCompletion { attachedPlayers.update { it - 1 } }

    /** 应用启动时调用。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start(scope: CoroutineScope) {
        // 切换页面时会短暂没有页面显示，退到后台一会儿后才断开
        val connected = foreground
            .transformLatest { visible ->
                if (!visible) delay(BACKGROUND_GRACE_MS)
                emit(visible)
            }
            .distinctUntilChanged()
        scope.launch {
            combine(sessionRepository.activeSession, connected) { session, visible -> session.takeIf { visible } }
                // 重新登录同一个账号时令牌变了，旧令牌的连接会被服务器断开，要用新令牌重连
                .distinctUntilChangedBy { it?.let { s -> s.key to s.accessToken } }
                .collectLatest { session -> session?.let { service.commands(it).collect(::dispatch) } }
        }
    }

    internal fun dispatch(command: RemoteCommand) {
        if (attachedPlayers.value > 0) {
            toPlayer.tryEmit(command)
            return
        }
        when (command) {
            is RemoteCommand.Play -> _playRequests.tryEmit(command.toPlaybackRequest())
            is RemoteCommand.DisplayMessage -> _idleMessages.tryEmit(command)
            else -> Unit
        }
    }

    internal companion object {
        const val BACKGROUND_GRACE_MS = 30_000L
        private const val BUFFER = 16
    }
}
