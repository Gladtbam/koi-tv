package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Immutable
import io.github.gladtbam.koi.core.model.OtherDevice
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.RemoteCommand
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.ServerResult
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** “在其他设备上继续看”面板显示的。 */
@Immutable
data class HandoverState(
    /** 开着的其他设备；还没问到时为 null。 */
    val devices: List<OtherDevice>? = null,
    /** 问不到服务器。 */
    val failed: Boolean = false,
    /** 正在转到哪一台；没在转时为 null。 */
    val target: OtherDevice? = null,
)

/** 把正在看的转到同一个账号的另一台设备上。 */
interface HandoverActions {
    val state: StateFlow<HandoverState>

    /** 要打开面板。跟着一起看的组时不能转，返回 false。 */
    fun open(): Boolean

    /** 面板开着时一直找。 */
    fun find()

    fun stopFinding()

    fun moveTo(device: OtherDevice)
}

/**
 * 见 [HandoverActions]。选了设备后先在这里暂停，让那台设备从这个位置播放；看到它真的播起来了，这里才停下。
 * 等了一会儿还没播起来，就在这里接着放，见 [PlayPause.holdForNow]。只在主线程上用。
 */
class Handover internal constructor(
    private val remote: RemoteControlService,
    private val stage: PlayerStage,
    private val scope: CoroutineScope,
    private val playPause: PlayPause,
    private val inGroup: () -> Boolean,
    /** 正在播的后面还排着哪些。 */
    private val upcoming: () -> List<String>,
    /** 没有播放器时为 null。 */
    private val positionMillis: () -> Long?,
    /** 选了的音轨，见 [PlaybackActions.chosenAudio]。 */
    private val audio: () -> Int?,
    private val notify: (PlayerNotice) -> Unit,
    /** 那台设备播起来了，这里停下。 */
    private val onMoved: () -> Unit,
) : HandoverActions {
    class Factory @Inject constructor(private val remote: RemoteControlService) {
        internal fun create(
            stage: PlayerStage,
            scope: CoroutineScope,
            playPause: PlayPause,
            inGroup: () -> Boolean,
            upcoming: () -> List<String>,
            positionMillis: () -> Long?,
            audio: () -> Int?,
            notify: (PlayerNotice) -> Unit,
            onMoved: () -> Unit,
        ) = Handover(remote, stage, scope, playPause, inGroup, upcoming, positionMillis, audio, notify, onMoved)
    }

    private val _state = MutableStateFlow(HandoverState())
    override val state: StateFlow<HandoverState> = _state.asStateFlow()

    private var finding: Job? = null

    override fun open(): Boolean {
        if (!inGroup()) return true
        notify(PlayerNotice.HANDOVER_IN_GROUP)
        return false
    }

    override fun find() {
        finding?.cancel()
        finding = scope.launch {
            while (true) {
                val session = stage.playing?.session ?: break
                when (val found = remote.otherDevices(session)) {
                    is ServerResult.Success -> _state.update { it.copy(devices = found.value, failed = false) }
                    // 找到过的照样留着，免得网络一抖就没了
                    is ServerResult.Failure -> _state.update { it.copy(failed = true) }
                }
                delay(FIND_INTERVAL_MS)
            }
        }
    }

    override fun stopFinding() {
        finding?.cancel()
        _state.update { it.copy(devices = null, failed = false) }
    }

    override fun moveTo(device: OtherDevice) {
        if (_state.value.target != null) return
        val playing = stage.playing ?: return
        val command = command(playing, positionMillis() ?: return)
        playPause.holdForNow()
        _state.update { it.copy(target = device) }
        scope.launch {
            val sent = remote.playOn(playing.session, device, command) is ServerResult.Success
            val moved = sent && startedOn(playing, device)
            _state.update { it.copy(target = null) }
            // 等的时候这里已经换了别的
            if (stage.playing !== playing) return@launch
            if (moved) return@launch onMoved()
            notify(PlayerNotice.HANDOVER_FAILED)
            playPause.resumeHeld()
        }
    }

    /** 用同一个版本、同样的音轨和字幕，后面排着的也带上。 */
    private fun command(playing: PlayingItem, positionMillis: Long): RemoteCommand.Play {
        val ready = stage.readyForCurrentItem
        val subtitle = ready?.selectedSubtitle
        return RemoteCommand.Play(
            itemIds = listOf(playing.id) +
                (stage.filmParts?.restAfter(playing.id).orEmpty() + upcoming()).take(MAX_UPCOMING),
            startPositionMillis = positionMillis,
            mediaSourceId = playing.version.id,
            audioStreamIndex = audio().forServer(),
            // 从手机传来的字幕只有这台电视上有，让那台设备自己选
            subtitleStreamIndex = if (ready != null && subtitle == null) {
                PlaybackRequest.SUBTITLES_OFF
            } else {
                subtitle.forServer()
            },
        )
    }

    private suspend fun startedOn(playing: PlayingItem, device: OtherDevice): Boolean =
        withTimeoutOrNull(START_WAIT_MS) {
            while (true) {
                delay(CHECK_INTERVAL_MS)
                val now = remote.playingElsewhere(playing.session)
                // 停在这一集上的不算：可能是它自己早先暂停着的
                if (now is ServerResult.Success && now.value.any {
                        it.sessionId == device.sessionId && it.itemId == playing.id && !it.isPaused
                    }
                ) {
                    break
                }
            }
        } != null

    internal companion object {
        const val FIND_INTERVAL_MS = 5_000L
        const val CHECK_INTERVAL_MS = 1_000L

        /** 手机上要打开播放页、开始缓冲，慢的服务器还要转码。 */
        const val START_WAIT_MS = 20_000L

        /** 都写在请求的地址里，太长会被拒绝。 */
        const val MAX_UPCOMING = 50
    }
}
