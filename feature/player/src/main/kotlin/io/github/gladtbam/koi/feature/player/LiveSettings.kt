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
import io.github.gladtbam.koi.core.model.VolumeBoost
import io.github.gladtbam.koi.player.engine.KoiPlayback
import io.github.gladtbam.koi.player.engine.PlaybackAdjustments
import kotlinx.coroutines.CoroutineScope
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
    private val night: NightTime,
    private val soundOutput: () -> SoundOutput,
    /** 播放中到了（true）或过了夜里那段时间，画面或声音跟着变了。 */
    private val onNightChanged: (began: Boolean) -> Unit = {},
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

    /** 画面的亮度。连着调时存得比改得慢，以这里的为准，不跟着设置变；到了、过了夜里那段时间才重新来。 */
    var pictureBrightnessPercent = PictureBrightness.DEFAULT_PERCENT
        private set

    /** 上次 [follow] 时是不是夜里那段时间；还没有过时为 null。 */
    private var followedNight: Boolean? = null

    private val audioSync = AudioSync(settings, applicationScope)

    /** 字幕的时间。 */
    val subtitles = SubtitleSync(stage, applicationScope, memory)

    /** 给新建的 [playback] 都设上，它要放音轨 [audio]、按 [method] 播放。 */
    fun applyTo(playback: KoiPlayback, playing: PlayingItem, audio: Int?, method: PlayMethod) {
        playback.setSubtitleTimings(playing.subtitleTiming, playing.subtitleTimings.second)
        playback.playbackSpeed = playbackSpeed
        playback.adjust(adjustments)
        playback.stereoSide = playing.stereoSide
        playback.volumeBoostDb = playing.volumeBoostDb
        playback.knownLoudness = playing.loudnessFor(audio, method)
        playback.episodeSound = playing.heard?.sound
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

    /** 换成 [now]，是 [NightTime] 给的：设置变了，或者到了、过了夜里那段时间。 */
    fun follow(now: PlaybackSettings) {
        val before = followedNight
        if (before != night.active) {
            followedNight = night.active
            val changed =
                now.pictureBrightnessPercent != pictureBrightnessPercent || now.nightMode != adjustments.nightMode
            pictureBrightnessPercent = now.pictureBrightnessPercent
            stage.update { it.copy(pictureBrightnessPercent = pictureBrightnessPercent, nightAdjusted = night.active) }
            if (before != null && changed) onNightChanged(night.active)
        }
        adjust(now.toAdjustments())
    }

    /** 换成 [saved]。音画同步正在连着调、还没存好时以调的为准。 */
    private fun adjust(saved: PlaybackAdjustments) {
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

    /** 开关夜间模式，记进设置，以后播放都按它；夜里那段时间里改的只在这次有效。 */
    fun setNightMode(enabled: Boolean) {
        if (night.setNightMode(enabled)) return
        scope.launch { settings.update { it.copy(nightMode = enabled) } }
    }

    /** 改声音正在用的设备的音画同步：正数让声音晚出现，负数让声音早出现。马上生效，见 [AudioSync]。 */
    fun updateAudioDelay(transform: (Long) -> Long) {
        audioSync.change(adjustments.audioDelays, soundOutput(), transform)?.let {
            adjust(adjustments.copy(audioDelays = it))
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

    /** 改画面的亮度，记进设置，以后播放都按它；夜里那段时间里改的只在这次有效。界面上马上变，不等存好。 */
    override fun setPictureBrightness(percent: Int) {
        val value = PictureBrightness.coerced(percent)
        pictureBrightnessPercent = value
        stage.update { it.copy(pictureBrightnessPercent = value) }
        if (night.setBrightness(value)) return
        // 刚过夜里那段时间，[follow] 可能还没跟上：不能等它来了又换回设置里原来的
        if (followedNight == true) {
            followedNight = false
            stage.update { it.copy(nightAdjusted = false) }
        }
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
}
