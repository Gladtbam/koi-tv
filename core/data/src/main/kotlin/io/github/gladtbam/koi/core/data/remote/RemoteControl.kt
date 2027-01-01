package io.github.gladtbam.koi.core.data.remote

import io.github.gladtbam.koi.core.data.DeviceNameSetting
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.model.InterfaceCommand
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.RemoteCommand
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.RemotePage
import io.github.gladtbam.koi.core.model.ServerChange
import io.github.gladtbam.koi.core.model.ServerMessage
import io.github.gladtbam.koi.core.model.toPlaybackRequest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 手机遥控 Koi。Koi 在前台、选好了账号时连着服务器接收指令；退到后台一会儿后断开，
 * 这时手机上就看不到 Koi 了（后台的应用不能自己打开播放页）。
 *
 * 有播放页时，所有指令都交给它（[playerCommands]）。没有播放页时，播放指令由应用打开播放页（[playRequests]），
 * 消息由应用弹出提示（[idleMessages]），暂停、跳转这些没有东西可控制，忽略。
 *
 * 操作界面的指令（[interfaceCommands]）和有没有播放页无关，总是由应用送到当前的窗口；要打开的页面见 [openRequests]。
 *
 * 同一条连接上还有服务器上的内容变了的通知（[serverChanges]），由 [ServerChanges] 处理。
 */
@Singleton
class RemoteControl @Inject constructor(
    private val readySession: ReadySession,
    private val service: RemoteControlService,
    private val deviceName: DeviceNameSetting,
) {
    private val attachedPlayers = MutableStateFlow(0)
    private val toPlayer = MutableSharedFlow<RemoteCommand>(extraBufferCapacity = BUFFER)
    private val _playRequests = MutableSharedFlow<PlaybackRequest>(extraBufferCapacity = BUFFER)
    private val _idleMessages = MutableSharedFlow<RemoteCommand.DisplayMessage>(extraBufferCapacity = BUFFER)
    private val _interfaceCommands = MutableSharedFlow<InterfaceCommand>(extraBufferCapacity = BUFFER)
    private val _openRequests = MutableSharedFlow<RemotePage>(extraBufferCapacity = 1)
    private val _serverChanges = MutableSharedFlow<ServerChange>(extraBufferCapacity = BUFFER)

    /** 没有播放页时收到的播放指令，应用据此打开播放页。 */
    val playRequests: SharedFlow<PlaybackRequest> = _playRequests.asSharedFlow()

    /** 没有播放页时收到的消息，应用弹出提示。 */
    val idleMessages: SharedFlow<RemoteCommand.DisplayMessage> = _idleMessages.asSharedFlow()

    /** 手机上按的方向键、打的字，还有要打开的页面。 */
    val interfaceCommands: SharedFlow<InterfaceCommand> = _interfaceCommands.asSharedFlow()

    /** 要打开的页面，由主页面的导航处理。 */
    val openRequests: SharedFlow<RemotePage> = _openRequests.asSharedFlow()

    /** 服务器上的内容变了的通知，原样转发。 */
    val serverChanges: SharedFlow<ServerChange> = _serverChanges.asSharedFlow()

    /** 有没有播放页。 */
    val hasPlayer: Flow<Boolean> = attachedPlayers.map { it > 0 }.distinctUntilChanged()

    /** 播放页收集它来接收指令；收集期间算作有播放页。 */
    fun playerCommands(): Flow<RemoteCommand> = toPlayer
        .onSubscription { attachedPlayers.update { it + 1 } }
        .onCompletion { attachedPlayers.update { it - 1 } }

    /** 应用启动时调用。 */
    fun start(scope: CoroutineScope) {
        scope.launch {
            // 给电视改了名就重新连接，手机上马上显示新的名字
            readySession.whileVisible.combine(deviceName.custom) { session, _ -> session }.collectLatest { session ->
                session?.let { service.messages(it).collect(::receive) }
            }
        }
    }

    private fun receive(message: ServerMessage) {
        when (message) {
            is RemoteCommand -> dispatch(message)
            is InterfaceCommand -> _interfaceCommands.tryEmit(message)
            is ServerChange -> _serverChanges.tryEmit(message)
        }
    }

    fun openPage(page: RemotePage) {
        _openRequests.tryEmit(page)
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

    private companion object {
        const val BUFFER = 16
    }
}
