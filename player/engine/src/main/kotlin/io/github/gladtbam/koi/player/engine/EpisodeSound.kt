package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.RepeatedSound
import io.github.gladtbam.koi.core.model.RepeatedSound.Companion.SPARSE
import io.github.gladtbam.koi.core.model.SoundPrint
import kotlin.math.max
import kotlin.math.min

/** 播放中听到了 [sound]，它在片子里从 [startMillis] 到 [endMillis]；[fromStart] 表示是从它的开头播过来的。 */
class HeardSound(val sound: RepeatedSound, val startMillis: Long, val endMillis: Long, val fromStart: Boolean)

/**
 * 边播边记一集的声音，用来认出每集都有的片头和片尾：记下前半段（最多 [OPENING_MINUTES] 分钟）和
 * 最后 [ENDING_MINUTES] 分钟的指纹，播完后和上一集比（[SoundComparison]）；以前认出来的 [known] 一播到就告诉 [onHeard]。
 *
 * 一集一个，换画质、断线重连换了播放器时接着用。只有 Koi 自己解码的声音听得到，直通给功放的听不到。
 * 在播放线程上听，[onHeard] 也在播放线程上调用；[known] 和 [stop] 可以在别的线程上用。
 */
class EpisodeSound(durationMillis: Long, private val onHeard: (HeardSound) -> Unit) {
    private val total = SoundPrint.frameAt(durationMillis)
    private val openingFrames = IntArray(min(total / 2, OPENING_MINUTES * FRAMES_PER_MINUTE))

    /** 结尾的指纹从片子的第几帧开始。 */
    val endingStart = max(total / 2, total - ENDING_MINUTES * FRAMES_PER_MINUTE)
    private val endingFrames = IntArray(total - endingStart)

    /** 还在听。 */
    @Volatile
    var listening = true
        private set

    @Volatile
    private var listeners = emptyList<SoundListener>()

    /** 这部剧里反复出现的声音。 */
    var known: List<RepeatedSound>
        get() = listeners.map { it.sound }
        set(value) {
            listeners = value.map(::SoundListener)
        }

    /** 前半段的指纹。 */
    val opening: IntArray get() = openingFrames

    /** 结尾的指纹。 */
    val ending: IntArray get() = endingFrames

    /** 不用听了：服务器片头、片尾的数据都有。 */
    fun stop() {
        listening = false
    }

    /** 要不要第 [frame] 帧：不要的不用算。 */
    internal fun wants(frame: Int): Boolean =
        listening && (frame < openingFrames.size || frame in endingStart until total)

    /** 听到了第 [frame] 帧，指纹是 [print]。 */
    fun hear(frame: Int, print: Int) {
        if (frame < openingFrames.size) openingFrames[frame] = print
        if (frame in endingStart until total) endingFrames[frame - endingStart] = print
        for (listener in listeners) listener.hear(frame, print)?.let(onHeard)
    }

    companion object {
        const val OPENING_MINUTES = 12
        const val ENDING_MINUTES = 8
        private const val FRAMES_PER_MINUTE = 60 * SoundPrint.FRAMES_PER_SECOND
    }
}

/**
 * 等着听到 [sound]：最近 3 秒和它的哪一段一样，就知道它从哪里开始、到哪里结束。从中间听起也认得出。
 *
 * 曲子里常有重复的小节，和几处都像，所以取最像的一处，连着 [STEADY] 帧都是同一处才算；说过以后到这一段播完都不再说。
 */
internal class SoundListener(val sound: RepeatedSound) {
    private val wanted = sound.frames

    /** 单数帧和双数帧各算各的，[sums] 里第 n 个是最近 [WINDOW] 个和到第 n 个为止的那一段一共差多少位。 */
    private val phases = Array(SPARSE) { Phase(IntArray(wanted.size), IntArray(WINDOW)) }

    private class Phase(val sums: IntArray, val recent: IntArray) {
        var count = 0
    }

    private var last = NOTHING

    /** 现在觉得是从第 [candidate] 帧开始的，已经连着 [steady] 帧。 */
    private var candidate = NOTHING
    private var steady = 0

    /** 上次说的那一段。 */
    private var told = IntRange.EMPTY

    fun hear(frame: Int, print: Int): HeardSound? {
        if (frame != last + 1) {
            phases.forEach { it.count = 0 }
            steady = 0
        }
        last = frame
        val matched = advance(phases[frame % SPARSE], print)
        if (matched == null || frame in told) {
            steady = 0
            return null
        }
        val start = frame - SPARSE * matched
        steady = if (steady > 0 && start - candidate in -SAME_PLACE..SAME_PLACE) steady + 1 else 1
        candidate = start
        if (steady < STEADY) return null
        told = start..start + SPARSE * wanted.size
        return HeardSound(
            sound = sound,
            startMillis = SoundPrint.millisAt(start).coerceAtLeast(0),
            endMillis = SoundPrint.millisAt(start) + sound.lengthMillis + TAIL_MS,
            fromStart = matched < WINDOW + LATE,
        )
    }

    /** 又听到一个；最近的和 [wanted] 的某一段一样时，返回最像的那一段到第几个为止。 */
    private fun advance(phase: Phase, print: Int): Int? {
        val slot = phase.count % WINDOW
        val oldest = phase.recent[slot]
        val full = phase.count >= WINDOW
        var best = -1
        for (index in wanted.indices.reversed()) {
            var sum = if (index > 0 && phase.count > 0) phase.sums[index - 1] else 0
            sum += SoundComparison.difference(print, wanted[index])
            if (full && index >= WINDOW) sum -= SoundComparison.difference(oldest, wanted[index - WINDOW])
            phase.sums[index] = sum
            if (index >= WINDOW - 1 && (best < 0 || sum <= phase.sums[best])) best = index
        }
        phase.recent[slot] = print
        phase.count++
        return best.takeIf { it >= 0 && phase.count >= WINDOW && phase.sums[it] <= ALIKE * WINDOW }
    }

    private companion object {
        const val NOTHING = -10

        /** 3 秒。 */
        const val WINDOW = 3 * SoundPrint.FRAMES_PER_SECOND / SPARSE
        const val ALIKE = 9

        /** 半秒。 */
        const val STEADY = SoundPrint.FRAMES_PER_SECOND / 2

        /** 开头 1 秒多没认出来，也算从头播过来的。 */
        const val LATE = (SoundPrint.FRAMES_PER_SECOND + STEADY) / SPARSE

        /** 相差不到四分之一秒是同一处。 */
        const val SAME_PLACE = SoundPrint.FRAMES_PER_SECOND / 4

        /** 一帧的窗口有三分之一秒，最后一帧之后还有一点声音。 */
        const val TAIL_MS = 250L
    }
}
