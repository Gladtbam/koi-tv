package io.github.gladtbam.koi.player.engine

import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.peerless2012.ass.AssRender
import io.github.peerless2012.ass.AssTrack
import io.github.peerless2012.ass.AssVideoColorSpace
import io.github.peerless2012.ass.media.AssHandler
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 两条字幕各自此刻的范围（没挪之前的原始位置）。 */
data class SubtitleLayouts(
    val primary: SubtitleLayout = SubtitleLayout.EMPTY,
    val secondary: SubtitleLayout = SubtitleLayout.EMPTY,
) {
    companion object {
        val EMPTY = SubtitleLayouts()
    }
}

/**
 * 第二条字幕。播放器自己只出一条字幕，第二条由 Koi 另外接：
 * - ASS：libass 已经读进了片子里所有的 ASS 字幕，第二条用另一个 libass 渲染器按原样式画，和第一条画在同一个字幕层里；
 * - 其他格式（SRT、PGS 等）：第二个 Media3 字幕渲染器解出来，交给界面和第一条一起画（[cues]）。
 *
 * 两条的位置按 [SubtitlePlacement] 摆。libass 画的和 Media3 画的在两个地方显示，所以互相告诉对方自己原本在哪：
 * 界面把 Media3 字幕的范围交给 [setCueLayouts]，字幕层把 libass 字幕的范围放进 [libassLayouts]。
 *
 * 主线程设置，播放线程、预渲染线程、显示线程读。
 */
@UnstableApi
internal class SecondarySubtitles(
    private val assHandler: AssHandler,
    private val assTracks: KoiAssSubtitleParserFactory,
) {
    /** 选了第二条字幕（不论什么格式）。这时 libass 画的字幕也要按两条来摆。 */
    @Volatile
    var isActive: Boolean = false
        private set

    /** 第二条是 ASS 时它在播放器里的格式 ID，由 libass 画；其余情况为 null。 */
    @Volatile
    var assFormatId: String? = null
        private set

    @Volatile
    var position: SecondarySubtitlePosition = SecondarySubtitlePosition.AVOID
        private set

    /**
     * 下半字幕的底边最低能到哪（字幕层高度的比例），见 [SubtitlePlacement.shifts]。
     * 控制栏打开时由界面设成控制栏上边缘的位置，收起时恢复为 [SubtitlePlacement.NO_LIMIT]。
     * 只有一条字幕时也按它摆。
     */
    @Volatile
    var bottomLimit: Float = SubtitlePlacement.NO_LIMIT
        private set

    /** 画面放大后裁掉了多少，见 [PictureCrop]。只有一条字幕时也要用。 */
    @Volatile
    var pictureCrop: PictureCrop = PictureCrop.NONE
        private set

    /** 这次播放裁过画面，libass 的边距可能不是 0；一直没裁过时不用去设。 */
    @Volatile
    var pictureCropped: Boolean = false
        private set

    /** ASS 对白放大几倍，见 [AssRendererSettings.setDialogueScale]。两条字幕一起变。 */
    @Volatile
    var dialogueScale: Float = 1f
        private set

    /** 这次播放改过对白的大小；一直是原大小时不用去设。 */
    @Volatile
    var dialogueScaled: Boolean = false
        private set

    /** libass 画的字幕的亮度，1 是原来的亮度，显示线程画的时候乘上。 */
    @Volatile
    var brightness: Float = 1f
        private set

    /** Media3 画的两条字幕的原始范围，界面算好交过来。 */
    @Volatile
    var cueLayouts: SubtitleLayouts = SubtitleLayouts.EMPTY
        private set

    private val _cues = MutableStateFlow<List<Cue>>(emptyList())

    /** 第二个 Media3 字幕渲染器此刻要显示的字幕（第二条是 ASS 时为空）。 */
    val cues: StateFlow<List<Cue>> = _cues.asStateFlow()

    private val _libassLayouts = MutableStateFlow(SubtitleLayouts.EMPTY)

    /** 屏幕上 libass 画的两条字幕的原始范围，显示线程每次上屏后更新。 */
    val libassLayouts: StateFlow<SubtitleLayouts> = _libassLayouts.asStateFlow()

    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    private val renderLock = Any()
    private var render: AssRender? = null
    private var released = false

    fun select(active: Boolean, assFormatId: String?) {
        if (isActive == active && this.assFormatId == assFormatId) return
        isActive = active
        this.assFormatId = assFormatId
        notifyChanged()
    }

    fun setPosition(position: SecondarySubtitlePosition) {
        if (this.position == position) return
        this.position = position
        notifyChanged()
    }

    fun setBottomLimit(limit: Float) {
        val value = limit.coerceIn(0f, SubtitlePlacement.NO_LIMIT)
        if (bottomLimit == value) return
        bottomLimit = value
        notifyChanged()
    }

    fun setPictureCrop(crop: PictureCrop) {
        if (pictureCrop == crop) return
        pictureCropped = true
        pictureCrop = crop
        notifyChanged()
    }

    fun setLook(dialogueScale: Float, brightness: Float) {
        if (this.dialogueScale == dialogueScale && this.brightness == brightness) return
        if (dialogueScale != 1f) dialogueScaled = true
        this.dialogueScale = dialogueScale
        this.brightness = brightness
        notifyChanged()
    }

    fun setCueLayouts(layouts: SubtitleLayouts) {
        if (cueLayouts == layouts) return
        cueLayouts = layouts
        // 只有 libass 画了字幕时，它的位置才会因此变
        if (isActive || bottomLimit < SubtitlePlacement.NO_LIMIT) notifyChanged()
    }

    /**
     * 有一条外挂字幕读完了，在读字幕的线程上调用。暂停时没有新的视频帧来触发重画，
     * 刚选的字幕这时才有内容，要重画一次。
     */
    fun onSubtitleLoaded() = notifyChanged()

    fun onCues(cues: List<Cue>) {
        _cues.value = cues
    }

    fun publishLibassLayouts(layouts: SubtitleLayouts) {
        _libassLayouts.value = layouts
    }

    /** 第二条是 ASS 时它的 libass 轨道；外挂字幕选中后才读，读到之前也为 null。 */
    fun assTrack(): AssTrack? = assTracks.track(assFormatId)

    /** 画 [track]（两条字幕中的哪条都行）时告诉 libass-android 的视频色彩空间，见 [SubtitleColors]。 */
    fun videoColorSpace(track: AssTrack?): AssVideoColorSpace =
        SubtitleColors.videoSpace(assHandler.videoColorSpace, assTracks.colorSpace(track))

    /**
     * 在预渲染线程上用第二个 libass 渲染器，第一次用时建好。已经 [release] 的话不执行，返回 null。
     * 位图缓存取第一条的一半：第二条一般只是对白。
     */
    fun <T> withRender(block: (AssRender) -> T): T? = synchronized(renderLock) {
        if (released) return null
        val render = render ?: assHandler.ass.createRender().also {
            it.setCacheLimit(assHandler.config.glyphSize, maxOf(1, assHandler.config.cacheSize / 2))
            render = it
        }
        block(render)
    }

    /** [listener] 在改设置的线程上执行：字幕层收到后重画。 */
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    /** 在释放 libass 之前调用。 */
    fun release() = synchronized(renderLock) {
        released = true
        render?.release()
        render = null
    }

    private fun notifyChanged() {
        listeners.forEach { it() }
    }
}
