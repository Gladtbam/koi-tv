package io.github.gladtbam.koi.core.data.dlna

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine

/** 播放状态，名字就是 UPnP 里的写法。 */
internal enum class TransportState {
    NO_MEDIA_PRESENT,
    STOPPED,

    /** 正在打开或缓冲。 */
    TRANSITIONING,
    PLAYING,
    PAUSED_PLAYBACK,
    ;

    /** 正在投屏：投屏的播放页开着，或者正要打开。 */
    val active: Boolean get() = this == TRANSITIONING || this == PLAYING || this == PAUSED_PLAYBACK
}

/**
 * 投屏的播放页该播什么、怎么播。
 *
 * 播放页按它现在的样子来，不是一条一条收指令：播放页打开要一会儿，这期间手机发来的暂停、跳转也不会漏。
 */
data class CastTarget(
    /** 第几次投屏。变了就是换了视频（或者重新播同一个）。 */
    val castId: Int,
    val media: CastMedia,
    val playing: Boolean,
    /** 最近一次跳转；没跳过时为 null。 */
    val seek: CastSeek?,
    /** 手机每发一次指令加一。播放页报告状态时带上它处理到了哪一次，见 [CastRenderer.report]。 */
    val revision: Int,
)

/** 跳到 [positionMillis]。[id] 变了就是又跳了一次。 */
data class CastSeek(val id: Int, val positionMillis: Long)

/** 播放页报告的播放情况。 */
data class CastPlayback(
    val playing: Boolean,
    val buffering: Boolean,
    val positionMillis: Long,
    /** 还不知道时长，或者是直播时为 null。 */
    val durationMillis: Long?,
)

/** 会通知手机的状态。位置不在里面，手机要自己来问。 */
internal data class CastStatus(
    val state: TransportState = TransportState.NO_MEDIA_PRESENT,
    /** 上一个视频是因为出错停下的。 */
    val failed: Boolean = false,
    val media: CastMedia? = null,
    val next: CastMedia? = null,
    val durationMillis: Long = 0,
)

/**
 * 投屏的状态：手机的指令（在网络线程上来）改 [target]，播放页照着播，再把实际情况报告回来。
 *
 * 手机发完指令常常马上来问状态，所以指令一收到状态就先改好，不等播放页执行。
 *
 * @param elapsedMillis 现在的时间，只用来算过了多久。
 */
internal class CastRenderer(private val elapsedMillis: () -> Long) {

    private val _target = MutableStateFlow<CastTarget?>(null)

    /** 播放页照它播放；为 null 时不该在播放。 */
    val target: StateFlow<CastTarget?> = _target.asStateFlow()

    private val _status = MutableStateFlow(CastStatus())
    val status: StateFlow<CastStatus> = _status.asStateFlow()

    /** [positionAt] 时的位置。手机每秒问一次位置，正在播放时按过去的时间推算，不用每次都到主线程上问播放器。 */
    private var position = 0L
    private var positionAt = 0L

    /** 播放页说已经能播了。还没有时，手机按播放只能算正在打开。 */
    private var ready = false

    /** 停着时手机先跳转，下次播放从这里开始。 */
    private var startAt = 0L
    private var lastCastId = 0
    private var lastSeekId = 0

    // ---- 手机的指令 ----

    /**
     * 换成 [media]。正在播放时马上换过去，不等手机再发播放；地址没变时当作手机又发了一遍，接着播。
     */
    @Synchronized
    fun setMedia(media: CastMedia) {
        val current = _status.value
        val target = _target.value
        if (target != null && target.media.url == media.url) {
            _target.value = target.copy(media = media)
            _status.value = current.copy(media = media)
            return
        }
        startAt = 0
        movePosition(0)
        _status.value = CastStatus(TransportState.STOPPED, media = media, durationMillis = media.durationMillis ?: 0)
        if (target != null) begin(media, target.playing)
    }

    /** 播完现在的接着播 [media]；null 时不接着播。 */
    @Synchronized
    fun setNext(media: CastMedia?) {
        if (_status.value.media == null) throw UpnpException(UpnpException.TRANSITION_NOT_AVAILABLE)
        _status.value = _status.value.copy(next = media)
    }

    /** 播放页上出错后再试一次也用它。 */
    @Synchronized
    fun play() {
        val status = _status.value
        val media = status.media ?: throw UpnpException(UpnpException.TRANSITION_NOT_AVAILABLE)
        val target = _target.value
        if (target == null) {
            begin(media, playing = true)
            return
        }
        if (!target.playing) movePosition(positionMillis())
        _target.value = target.copy(playing = true, revision = target.revision + 1)
        _status.value = status.copy(state = if (ready) TransportState.PLAYING else TransportState.TRANSITIONING)
    }

    @Synchronized
    fun pause() {
        val target = _target.value ?: throw UpnpException(UpnpException.TRANSITION_NOT_AVAILABLE)
        movePosition(positionMillis())
        _target.value = target.copy(playing = false, revision = target.revision + 1)
        _status.value = _status.value.copy(state = TransportState.PAUSED_PLAYBACK)
    }

    /** 没在播放时也不算错：很多应用投屏前先发一次停止。 */
    @Synchronized
    fun stop() = stopped()

    @Synchronized
    fun seek(positionMillis: Long) {
        val status = _status.value
        if (status.media == null) throw UpnpException(UpnpException.TRANSITION_NOT_AVAILABLE)
        val wanted = if (status.durationMillis > 0) {
            positionMillis.coerceAtMost(status.durationMillis)
        } else {
            positionMillis
        }
        movePosition(wanted)
        val target = _target.value
        if (target == null) {
            startAt = wanted
        } else {
            _target.value = target.copy(seek = CastSeek(++lastSeekId, wanted), revision = target.revision + 1)
        }
    }

    /** 跳到下一个，没有时报错。 */
    @Synchronized
    fun next() {
        val next = _status.value.next ?: throw UpnpException(UpnpException.ILLEGAL_SEEK_TARGET)
        val playing = _target.value?.playing ?: throw UpnpException(UpnpException.TRANSITION_NOT_AVAILABLE)
        beginNext(next, playing)
    }

    /** 停下并忘掉视频：手机发来空地址，或者不再接收投屏了。 */
    @Synchronized
    fun clear() {
        _target.value = null
        startAt = 0
        movePosition(0)
        _status.value = CastStatus()
    }

    /**
     * 停下 [FORGET_AFTER_MS] 以后忘掉视频。局域网里谁都能来问放过什么，地址里又常带着那边服务器的令牌，不能一直留着。
     * 投屏的播放页还开着时（[screenOpen]）不算停下：播不了时它停在出错页，过多久按重试都要能接着播。
     * 一直运行到取消。
     */
    suspend fun forgetWhenIdle(screenOpen: Flow<Boolean>) =
        combine(status, screenOpen) { status, open -> status.state == TransportState.STOPPED && !open }
            .collectLatest { idle ->
                if (!idle) return@collectLatest
                delay(FORGET_AFTER_MS)
                forget()
            }

    @Synchronized
    private fun forget() {
        // 刚好又开始播了
        if (_status.value.state == TransportState.STOPPED) clear()
    }

    // ---- 播放页的报告 ----

    /**
     * 实际的播放情况，状态变了、跳转了时报告，不用定时报。[revision] 是播放页处理到的指令：
     * 手机刚发了新指令、播放页还没处理时，报告的是旧的情况，不要。
     */
    @Synchronized
    fun report(castId: Int, revision: Int, playback: CastPlayback) {
        val target = _target.value ?: return
        if (target.castId != castId || revision < target.revision) return
        ready = !playback.buffering
        movePosition(playback.positionMillis)
        if (target.playing != playback.playing) _target.value = target.copy(playing = playback.playing)
        val status = _status.value
        _status.value = status.copy(
            state = when {
                !playback.playing -> TransportState.PAUSED_PLAYBACK
                playback.buffering -> TransportState.TRANSITIONING
                else -> TransportState.PLAYING
            },
            durationMillis = playback.durationMillis ?: status.durationMillis,
        )
    }

    /** 播完了。手机给过下一个时接着播，否则停下，位置留在结尾：有的应用靠它知道该播下一集了。 */
    @Synchronized
    fun ended(castId: Int) {
        if (_target.value?.castId != castId) return
        val status = _status.value
        if (status.next != null) {
            beginNext(status.next, playing = true)
            return
        }
        stopped()
        if (status.durationMillis > 0) movePosition(status.durationMillis)
    }

    /** 播不了。再播放时从这里接着来。 */
    @Synchronized
    fun failed(castId: Int) {
        if (_target.value?.castId != castId) return
        stopped()
        startAt = position
        _status.value = _status.value.copy(failed = true)
    }

    /** 用户离开了播放页，或者播放页没能打开。 */
    @Synchronized
    fun left(castId: Int) {
        if (_target.value?.castId == castId) stopped()
    }

    // ---- 给手机看的 ----

    /** 现在的位置。停下以后是停下时的位置。 */
    @Synchronized
    fun positionMillis(): Long {
        val status = _status.value
        if (status.state != TransportState.PLAYING) return position
        val now = position + (elapsedMillis() - positionAt)
        return if (status.durationMillis > 0) now.coerceAtMost(status.durationMillis) else now
    }

    private fun begin(media: CastMedia, playing: Boolean) {
        val seek = startAt.takeIf { it > 0 }?.let { CastSeek(++lastSeekId, it) }
        startAt = 0
        ready = false
        movePosition(seek?.positionMillis ?: 0)
        _target.value = CastTarget(++lastCastId, media, playing, seek, revision = 0)
        _status.value = _status.value.copy(
            state = if (playing) TransportState.TRANSITIONING else TransportState.PAUSED_PLAYBACK,
            failed = false,
        )
    }

    private fun beginNext(next: CastMedia, playing: Boolean) {
        startAt = 0
        _status.value = CastStatus(TransportState.STOPPED, media = next, durationMillis = next.durationMillis ?: 0)
        begin(next, playing)
    }

    private fun stopped() {
        movePosition(positionMillis())
        _target.value = null
        startAt = 0
        ready = false
        val status = _status.value
        if (status.state != TransportState.NO_MEDIA_PRESENT) _status.value = status.copy(state = TransportState.STOPPED)
    }

    private fun movePosition(positionMillis: Long) {
        position = positionMillis
        positionAt = elapsedMillis()
    }

    internal companion object {
        /** 停下后手机上还能接着播的时间。 */
        const val FORGET_AFTER_MS = 5 * 60_000L
    }
}
