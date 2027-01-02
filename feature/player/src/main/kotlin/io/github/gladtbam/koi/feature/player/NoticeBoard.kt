package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.RemoteCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 画面上只显示一会儿的提示，以及手机发来的消息：到时间自己收起，后来的换掉前面的。[showNotice] 把提示放进界面状态。 */
internal class NoticeBoard(
    private val scope: CoroutineScope,
    /** 左上角写不写正在播的是哪一集。 */
    private val showTitle: (Boolean) -> Unit = {},
    private val showNotice: (PlayerNotice?) -> Unit,
) {
    constructor(scope: CoroutineScope, stage: PlayerStage) : this(
        scope,
        showTitle = { shown -> stage.update { it.copy(showsNewTitle = shown) } },
        showNotice = { notice -> stage.update { it.copy(notice = notice) } },
    )

    private val _message = MutableStateFlow<RemoteMessage?>(null)

    /** 手机发来的消息；没有时为 null。 */
    val message: StateFlow<RemoteMessage?> = _message.asStateFlow()

    /** 真正开始播放时再显示的提示：转码起步要等一会儿，加载时就显示的话没等画面出来就消失了。 */
    var whenStarted: PlayerNotice? = null

    /** 真正开始播放时，在左上角写一会儿是哪一集。 */
    var titleWhenStarted = false

    private var titleJob: Job? = null
    private var noticeJob: Job? = null
    private var messageJob: Job? = null

    fun show(notice: PlayerNotice, durationMillis: Long = NOTICE_MS) {
        noticeJob?.cancel()
        showNotice(notice)
        noticeJob = scope.launch {
            delay(durationMillis)
            showNotice(null)
        }
    }

    /** 开始播放了，显示 [whenStarted] 和片名。 */
    fun onStarted() {
        whenStarted?.let { show(it, LONG_NOTICE_MS) }
        whenStarted = null
        if (!titleWhenStarted) return
        titleWhenStarted = false
        titleJob?.cancel()
        showTitle(true)
        titleJob = scope.launch {
            delay(TITLE_MS)
            showTitle(false)
        }
    }

    fun show(command: RemoteCommand.DisplayMessage) {
        messageJob?.cancel()
        val duration = (command.timeoutMillis ?: MESSAGE_MS).coerceIn(MESSAGE_MIN_MS, MESSAGE_MAX_MS)
        _message.value = RemoteMessage(command.header?.takeIf { it.isNotBlank() }, command.text)
        messageJob = scope.launch {
            delay(duration)
            _message.value = null
        }
    }

    companion object {
        const val NOTICE_MS = 3_000L

        /** 要多看一会儿的提示。 */
        const val LONG_NOTICE_MS = 6_000L

        /** 左上角的片名显示这么久。 */
        const val TITLE_MS = 6_000L

        /** 手机发来的消息没说显示多久时用的时长，以及最短、最长。 */
        private const val MESSAGE_MS = 5_000L
        private const val MESSAGE_MIN_MS = 2_000L
        private const val MESSAGE_MAX_MS = 30_000L
    }
}
