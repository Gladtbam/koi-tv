package io.github.gladtbam.koi.core.model

/**
 * 一段声音的指纹：从片子的第 [start] 帧起，每帧一个数，没听到或没有声音的是 [UNKNOWN]。
 * 同一段音乐在不同集里的指纹几乎一样，用来认出片头、片尾；从指纹还原不出声音。
 */
class SoundPrint(val start: Int, val frames: IntArray) {
    /** 听到了多少帧。 */
    val heard: Int get() = frames.count { it != UNKNOWN }

    companion object {
        const val UNKNOWN = 0
        const val FRAMES_PER_SECOND = 16
        const val FRAME_MS = 1_000.0 / FRAMES_PER_SECOND

        fun frameAt(millis: Long): Int = (millis * FRAMES_PER_SECOND / 1_000).toInt()

        fun millisAt(frame: Int): Long = frame * 1_000L / FRAMES_PER_SECOND
    }
}

/**
 * 一部剧里反复出现的一段声音，多半是片头曲或片尾曲：[frames] 是它的指纹，隔一帧取一个，每秒 8 个。
 * [confirmed] 表示用户按提示跳过过，确实是想跳过的；自动跳过只跳这样的。
 */
class RepeatedSound(val frames: IntArray, val confirmed: Boolean = false) {
    val lengthMillis: Long get() = SoundPrint.millisAt(frames.size * SPARSE)

    fun confirm(confirmed: Boolean = true): RepeatedSound =
        if (confirmed == this.confirmed) this else RepeatedSound(frames, confirmed)

    companion object {
        /** 存下来的指纹隔几帧取一个。拿每一帧去和它比，错开的不到半帧，认得一样准，存的少一半。 */
        const val SPARSE = 2
    }
}

/** 某一集 [itemId] 前半段或后半段的指纹 [frames]，隔 [RepeatedSound.SPARSE] 帧取一个，等着和下一集比。 */
class EpisodePrint(val itemId: String, val frames: IntArray)

/** 一部剧记下的声音：反复出现的 [repeated]，最近认出来的在前；还有上一集的开头和结尾。 */
class SeriesSounds(
    val repeated: List<RepeatedSound> = emptyList(),
    val opening: EpisodePrint? = null,
    val ending: EpisodePrint? = null,
)
