package io.github.gladtbam.koi.feature.player

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Player
import io.github.gladtbam.koi.core.model.ControlButton
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.player.engine.KoiPlayback

/** 播放页右侧的面板。[parent] 是按返回键回到的面板，null 表示收起。 */
internal enum class SidePanel {
    Subtitles,
    Audio,
    Quality,
    Speed,
    Picture,
    SleepTimer,

    /** 输入时间跳过去。 */
    JumpToTime,

    /** 从手机添加字幕，从字幕面板进入。 */
    LocalSubtitles,

    /** 在线字幕，从字幕面板进入。 */
    SubtitleSearch,

    /** 在线字幕的搜索语言。 */
    SubtitleLanguages,

    /** 不常用的几项：简介和演职人员、转到其他设备、逐帧、截图、童锁。 */
    More,

    /** 在手机上查看截图，从“更多”进入。 */
    Screenshots,

    /** 简介和演职人员，从“更多”进入。 */
    About,

    /** 一个人的其他作品，从 [About] 进入。 */
    PersonWorks,

    /** 在其他设备上继续看，从“更多”进入。 */
    Handover,

    /** 什么时候显示网速和缓冲，从“更多”进入。 */
    LoadingDisplay,
    ;

    val parent: SidePanel?
        get() = when (this) {
            LocalSubtitles, SubtitleSearch -> Subtitles
            SubtitleLanguages -> SubtitleSearch
            Screenshots, About, Handover, LoadingDisplay -> More
            PersonWorks -> About
            else -> null
        }
}

/** 画面上现在盖着什么。按键怎么改它们见 [PlayerKeys]，自动收起由播放页计时。 */
@Stable
internal class PlayerOverlays {
    var controls by mutableStateOf(false)

    /** 控制栏下方焦点所在的那一排（章节、本季剧集）；焦点在进度条或按钮上时为 null。 */
    var row by mutableStateOf<OsdRow?>(null)

    /** 右侧面板，同时只开一个。 */
    var panel by mutableStateOf<SidePanel?>(null)

    /** 从“更多”里打开了哪个按钮的面板：按返回键先回到“更多”，焦点在它上面。 */
    var fromMore by mutableStateOf<ControlButton?>(null)

    /** 播放信息。 */
    var info by mutableStateOf(false)

    /** 暂停一会儿没按键时，压暗画面显示片名和简介。 */
    var pauseInfo by mutableStateOf(false)

    /** 暂停着一帧一帧地看：左右键走一帧。画面上只有一小行提示。 */
    var frameStep by mutableStateOf(false)

    /** 童锁开着：什么都不显示，按键也到不了这里，见 [ChildLock]。 */
    var locked by mutableStateOf(false)
        private set

    /** 第一次播放时的按键说明。 */
    var keyHelp by mutableStateOf(false)

    /** 正在播的可跳过片段；没有时为 null。 */
    var segment by mutableStateOf<MediaSegment?>(null)

    /** 右下角正提示着可以跳过的片段：进入片段时提示一会儿。 */
    var skipPrompt by mutableStateOf<MediaSegment?>(null)

    /** 右下角正提示着按返回键回到跳转前的位置。 */
    var jumpBack by mutableStateOf(false)

    /** 按过一次返回键，再按一次就退出。 */
    var exitArmed by mutableStateOf(false)

    /** 跳到指定时间的面板里已经输入的数字，见 [TimeEntry]。 */
    var typedTime by mutableStateOf("")

    /** 每次按键加一，用来重新计算收起控制栏的时间。 */
    var interactions by mutableIntStateOf(0)
        private set

    /** 最近一次按键是什么时候，换播放器时接着用。 */
    private var touchedAt = 0L

    /** 按了键，或者动了鼠标。 */
    fun touch(now: Long = SystemClock.elapsedRealtime()) {
        interactions++
        touchedAt = now
    }

    /** 再过多久就有 [timeoutMillis] 没按键了；早就没在按了时为 0。 */
    fun idleIn(timeoutMillis: Long, now: Long = SystemClock.elapsedRealtime()): Long =
        (timeoutMillis - (now - touchedAt)).coerceIn(0, timeoutMillis)

    /** 换了播放器，接着 [last] 的。[keepsControls]：控制栏设成了一直显示，原来开着的还开着。 */
    fun continueFrom(last: PlayerOverlays, keepsControls: Boolean) {
        controls = keepsControls && last.controls
        touchedAt = last.touchedAt
    }

    /** 方向键和确认键在用来移动焦点，不按绑定执行。 */
    val takesFocus: Boolean get() = controls || panel != null || info

    /** 有东西盖着画面，在逐帧看或者锁着，跳过提示先收起。 */
    val covered: Boolean get() = takesFocus || pauseInfo || keyHelp || frameStep || locked

    /** 收起面板和播放信息，打开控制栏。 */
    fun openControls() {
        fromMore = null
        panel = null
        info = false
        controls = true
    }

    fun openPanel(target: SidePanel) {
        fromMore = null
        controls = false
        info = false
        typedTime = ""
        panel = target
    }

    fun openInfo() {
        fromMore = null
        controls = false
        panel = null
        info = true
    }

    /** 打开收在“更多”里的 [button]。 */
    fun openFromMore(button: ControlButton) {
        open(button)
        if (!controls) fromMore = button
    }

    /** 从面板或播放信息里按了返回键：回到打开它的那一页，没有就收起。 */
    fun closePanel() {
        val more = SidePanel.More.takeIf { fromMore != null && panel != SidePanel.More }
        panel = panel?.parent ?: more
        info = false
    }

    /** 打开控制栏，焦点直接到 [target] 那一排。 */
    fun openRow(target: OsdRow) {
        openControls()
        row = target
    }

    /** 收起别的，开始逐帧看。 */
    fun openFrameStep() {
        controls = false
        panel = null
        info = false
        frameStep = true
    }

    /** 开了童锁（[locked]）就全部收起；解锁后和平时一样。 */
    fun showLock(locked: Boolean) {
        this.locked = locked
        if (!locked) return
        controls = false
        panel = null
        info = false
        pauseInfo = false
        frameStep = false
        exitArmed = false
    }

    fun clearSegment() {
        skipPrompt = null
        segment = null
    }
}

/** 每个播放器一份。[keepsControls]：控制栏设成了一直显示，换播放器时也开着。 */
@Composable
internal fun rememberOverlays(playback: KoiPlayback?, keepsControls: Boolean): PlayerOverlays {
    val last = remember { arrayOfNulls<PlayerOverlays>(1) }
    return remember(playback) {
        PlayerOverlays().also { overlays ->
            last[0]?.let { overlays.continueFrom(it, keepsControls) }
            last[0] = overlays
        }
    }
}

/** 跳转。连按快进快退时先只移动进度条上的位置，停下来再真正跳，连按几下只跳一次。 */
@Stable
internal class Scrubber(
    private val player: Player,
    private val onSeek: (positionMillis: Long) -> Unit,
    /** 快进快退和拖动，停在附近就行。 */
    private val onSeekNear: (positionMillis: Long) -> Unit = onSeek,
) {
    constructor(player: Player, actions: PlaybackActions) : this(player, actions::seekTo, actions::seekNear)

    /** 拖动到了哪里，还没真正跳过去；没在拖动时为 null。 */
    var target by mutableStateOf<Long?>(null)
        private set

    /** 鼠标或手指还按着，松开才跳。 */
    private var held by mutableStateOf(false)

    /** 用按键移到的位置，停下来一会儿后要自己跳过去；没有时为 null。 */
    val settling: Long? get() = target.takeIf { !held }

    private val duration: Long? get() = player.duration.takeIf { it != C.TIME_UNSET }

    /** 快进或快退一步。[repeatCount] 是按住时的第几次重复，按住越久每步越大；这次重复不走时返回 false。 */
    fun step(forward: Boolean, repeatCount: Int, stepMillis: Long): Boolean {
        val step = SeekSteps.stepMillis(repeatCount, stepMillis) ?: return false
        held = false
        target = SeekSteps.target(target ?: player.currentPosition, step, forward, duration)
        return true
    }

    /** 用鼠标或手指拖到了 [positionMillis]，还没松开。 */
    fun moveTo(positionMillis: Long) {
        held = true
        target = positionMillis
    }

    /** 跳到拖动的位置。 */
    fun commit() {
        target?.let(onSeekNear)
        target = null
    }

    fun cancel() {
        target = null
    }

    /** 马上跳到 [positionMillis]，比如章节的开头。还没跳过去的拖动作废，不然过一会儿又跳回拖动的位置。 */
    fun seekTo(positionMillis: Long) {
        target = null
        onSeek(positionMillis)
    }

    /** 从正在播的位置后退或前进 [stepMillis]，马上跳。 */
    fun seekBy(forward: Boolean, stepMillis: Long) {
        target = SeekSteps.target(player.currentPosition, stepMillis, forward, duration)
        commit()
    }

    /** 后退或前进一大步，见 [SeekSteps.bigStepMillis]。 */
    fun bigStep(forward: Boolean) = seekBy(forward, SeekSteps.bigStepMillis(duration))
}
