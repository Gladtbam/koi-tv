package io.github.gladtbam.koi.core.data.dlna

import android.media.AudioManager
import kotlin.math.roundToInt

/**
 * 电视的媒体音量。系统的音量一般只有十几格，换算回来和手机设的数对不上：手机每次加 1 时，
 * 读到的还是原来的数，就永远加不上去。所以记着手机设的数，格数没被遥控器改过时就回答它。
 */
internal class TvVolume(private val audio: AudioManager) : RendererVolume {
    private class Requested(val volume: Int, val step: Int)

    @Volatile
    private var requested: Requested? = null

    private val steps = VolumeSteps(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))

    override var volume: Int
        get() {
            val step = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            return requested?.takeIf { it.step == step }?.volume ?: steps.toVolume(step)
        }
        set(value) = change {
            val step = steps.toStep(value)
            // 显示系统的音量条，电视前的人看得到音量在变
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, AudioManager.FLAG_SHOW_UI)
            requested = Requested(value, step)
        }

    override var muted: Boolean
        get() = audio.isStreamMute(AudioManager.STREAM_MUSIC)
        set(value) = change {
            val direction = if (value) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        }

    /** 勿扰模式下系统不让应用改音量，会抛出异常。 */
    private inline fun change(action: () -> Unit) = try {
        action()
    } catch (_: SecurityException) {
        throw UpnpException(UpnpException.ACTION_FAILED)
    }
}

/** 0 到 [MAX_VOLUME] 的音量和系统的格数互相换算。[max] 是最大的格数。 */
internal class VolumeSteps(private val max: Int) {

    fun toStep(volume: Int): Int {
        val step = (volume.toFloat() * max / MAX_VOLUME).roundToInt()
        // 不是 0 就要有声音
        return if (volume > 0) step.coerceAtLeast(1) else step
    }

    fun toVolume(step: Int): Int = if (max <= 0) 0 else (step.toFloat() * MAX_VOLUME / max).roundToInt()
}
