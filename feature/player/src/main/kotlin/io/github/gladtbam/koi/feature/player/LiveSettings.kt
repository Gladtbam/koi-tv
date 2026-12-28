package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.PictureBrightness
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.StereoSide
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.SubtitleTiming
import io.github.gladtbam.koi.core.model.VolumeBoost
import io.github.gladtbam.koi.player.engine.KoiPlayback
import io.github.gladtbam.koi.player.engine.PlaybackAdjustments
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 播放中能改、马上生效、不用换播放器的：字幕的时间和样子、声音、播放速度、画面比例。
 * 有的记进设置，以后都按它；有的按剧或按文件记；播放速度只在这次观看内有效。
 */
internal class LiveSettings(
    private val stage: PlayerStage,
    private val scope: CoroutineScope,
    /** 应用级的：改完马上退出播放也能存上。 */
    private val applicationScope: CoroutineScope,
    private val settings: PlaybackSettingsRepository,
    private val memory: PlaybackMemoryRepository,
    private val soundOutput: () -> SoundOutput,
) : LiveAdjustments {
    /**
     * 播放速度，这次观看内一直用：自动播下一集、换画质、改由服务器转码时照样设上；退出播放页后回到 1。
     * 跟着一起看的组时固定为 1。
     */
    var playbackSpeed = 1f
        private set

    /** 夜间模式、对白增强这些跟着设置走：面板里切换时改的也是设置，改了马上生效，见 [adjust]。 */
    var adjustments = PlaybackSettings().toAdjustments()
        private set

    private val audioSync = AudioSync(settings, applicationScope)

    /** 给新建的 [playback] 都设上，它要放音轨 [audio]、按 [method] 播放。 */
    fun applyTo(playback: KoiPlayback, playing: PlayingItem, audio: Int?, method: PlayMethod) {
        playback.subtitleTiming = playing.subtitleTiming
        playback.playbackSpeed = playbackSpeed
        playback.adjust(adjustments)
        playback.stereoSide = playing.stereoSide
        playback.volumeBoostDb = playing.volumeBoostDb
        playback.knownLoudness = playing.loudnessFor(audio, method)
    }

    /** 开始跟着一起看的组：大家都按正常速度播。 */
    fun resetSpeed() {
        playbackSpeed = 1f
    }

    fun setPlaybackSpeed(speed: Float) {
        playbackSpeed = speed
        stage.playback.value?.playbackSpeed = speed
        stage.update { it.copy(playbackSpeed = speed) }
    }

    /** 换成 [saved]。音画同步正在连着调、还没存好时以调的为准。 */
    fun adjust(saved: PlaybackAdjustments) {
        val changed = saved.copy(audioDelays = audioSync.current(saved.audioDelays))
        adjustments = changed
        stage.playback.value?.adjust(changed)
        stage.update { it.withAdjustments(changed) }
    }

    /** 改字幕大小和亮度，记进设置，以后播放都按它。 */
    override fun updateSubtitleLook(transform: (SubtitleLook) -> SubtitleLook) {
        scope.launch { settings.update { it.copy(subtitleLook = transform(it.subtitleLook)) } }
    }

    /** 改对白增强的档位，记进设置，以后播放都按它。 */
    override fun setDialogueBoost(level: DialogueBoost) {
        scope.launch { settings.update { it.copy(dialogueBoost = level) } }
    }

    /** 开关统一各片音量，记进设置，以后播放都按它。 */
    override fun setVolumeLeveling(enabled: Boolean) {
        scope.launch { settings.update { it.copy(volumeLeveling = enabled) } }
    }

    /** 开关夜间模式，记进设置，以后播放都按它。 */
    fun setNightMode(enabled: Boolean) {
        scope.launch { settings.update { it.copy(nightMode = enabled) } }
    }

    /** 改声音正在用的设备的音画同步：正数让声音晚出现，负数让声音早出现。马上生效，见 [AudioSync]。 */
    fun updateAudioDelay(transform: (Long) -> Long) {
        audioSync.change(adjustments.audioDelays, soundOutput(), transform)?.let { adjust(adjustments.copy(audioDelays = it)) }
    }

    /**
     * 在当前的字幕延迟上改：正数让字幕晚出现，负数让字幕早出现，最多前后各 [MAX_SUBTITLE_DELAY_MS]。
     * 校正越播越偏时算出的开头的延迟可能更多，这时从那里往回调，不一下子跳回上限。
     * 按住方向键时按键来得比界面刷新快，所以由这里按最新的值算，不用界面上显示的。
     * 马上生效，停下来一会儿后记下，下次播放这个文件照样用。
     */
    fun updateSubtitleDelay(transform: (Long) -> Long) {
        val playing = stage.playing ?: return
        val delay = playing.subtitleTiming.delayMillis
        val limit = maxOf(MAX_SUBTITLE_DELAY_MS, abs(delay))
        val value = transform(delay).coerceIn(-limit, limit)
        if (value != delay) setSubtitleTiming(playing, playing.subtitleTiming.copy(delayMillis = value))
    }

    /**
     * 字幕越播越偏时校正：在前面把字幕调准后按一次，往后播一段再调准后按一次，由两处算出快慢，这部剧以后都用它。
     * 离第一处还太近时改用这里作为第一处；已经校正过时取消校正。[position] 是视频播到哪。
     */
    fun alignSubtitles(position: Long) {
        val playing = stage.playing ?: return
        val timing = playing.subtitleTiming
        val here = SubtitleTiming.Aligned(position, timing.delayMillis)
        val fit = playing.alignedSubtitles?.let { SubtitleTiming.fit(it, here) }
        playing.alignedSubtitles = here.takeIf { timing.driftPpm == 0 && fit == null }
        val alignment = when {
            timing.driftPpm != 0 -> SubtitleAlignment.None
            fit == null -> SubtitleAlignment.First(position)
            fit is SubtitleTiming.Fit.Drift -> SubtitleAlignment.None
            fit == SubtitleTiming.Fit.Same -> SubtitleAlignment.Same
            else -> SubtitleAlignment.TooDifferent
        }
        stage.update { it.copy(subtitleAlignment = alignment) }
        val changed = when {
            timing.driftPpm != 0 -> timing.copy(driftPpm = 0)
            fit is SubtitleTiming.Fit.Drift -> fit.timing
            else -> return
        }
        setSubtitleTiming(playing, changed)
        applicationScope.launch { memory.rememberSubtitleDrift(playing.session, playing.group, changed.driftPpm) }
    }

    /** 换了字幕：前一条字幕对准的那一处不能和后一条的一起算。 */
    fun forgetAlignment() {
        val playing = stage.playing ?: return
        if (playing.alignedSubtitles == null) return
        playing.alignedSubtitles = null
        stage.update { it.copy(subtitleAlignment = SubtitleAlignment.None) }
    }

    private fun setSubtitleTiming(playing: PlayingItem, timing: SubtitleTiming) {
        playing.subtitleTiming = timing
        stage.playback.value?.subtitleTiming = timing
        stage.update { it.copy(subtitleTiming = timing) }
        // 连按调整时只在最后存一次；放在应用级作用域里，马上退出播放也能存上
        playing.subtitleDelaySaveJob?.cancel()
        playing.subtitleDelaySaveJob = applicationScope.launch {
            delay(DELAY_SAVE_DELAY_MS)
            memory.rememberSubtitleDelay(playing.session, playing.id, playing.version.id, timing.delayMillis)
        }
    }

    /** 换画面比例，这部剧以后都用它。 */
    override fun setPictureSize(size: PictureSize) {
        val playing = stage.playing ?: return
        if (size == playing.pictureSize) return
        playing.pictureSize = size
        stage.update { it.copy(pictureSize = size) }
        applicationScope.launch { memory.rememberPictureSize(playing.session, playing.group, size) }
    }

    /** 改画面的亮度，记进设置，以后播放都按它。界面上马上变，不等存好。 */
    override fun setPictureBrightness(percent: Int) {
        val value = PictureBrightness.coerced(percent)
        stage.update { it.copy(pictureBrightnessPercent = value) }
        scope.launch { settings.update { it.copy(pictureBrightnessPercent = value) } }
    }

    /** 立体声音轨听左右哪一边，这部剧以后都用它。 */
    override fun setStereoSide(side: StereoSide) {
        val playing = stage.playing ?: return
        playing.stereoSide = side
        stage.playback.value?.stereoSide = side
        stage.update { it.copy(stereoSide = side) }
        applicationScope.launch { memory.rememberStereoSide(playing.session, playing.group, side) }
    }

    /** 音量调高或调低几档，这部剧以后都用它。 */
    override fun stepVolumeBoost(steps: Int) {
        stage.playing?.let { setVolumeBoost(VolumeBoost.stepped(it.volumeBoostDb, steps)) }
    }

    override fun setVolumeBoost(db: Int) {
        val playing = stage.playing ?: return
        if (db == playing.volumeBoostDb) return
        playing.volumeBoostDb = db
        stage.playback.value?.volumeBoostDb = db
        stage.update { it.copy(volumeBoostDb = db) }
        applicationScope.launch { memory.rememberVolumeBoost(playing.session, playing.group, db) }
    }

    companion object {
        /** 字幕延迟最多前后各调这么多；再多多半是字幕对应的不是这个版本。 */
        const val MAX_SUBTITLE_DELAY_MS = 60_000L

        /** 停止调整字幕时间这么久后才存下。 */
        const val DELAY_SAVE_DELAY_MS = 1_000L
    }
}
