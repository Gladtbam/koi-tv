package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.StereoSide

/** 只听一边时把那一边的声音复制到另一边，两个喇叭放的一样。只处理解码出来的立体声，直通给功放的不经过这里。 */
internal class StereoSideAudioProcessor : Pcm16AudioProcessor() {

    /** 在主线程上改，马上生效。 */
    @Volatile
    var side: StereoSide = StereoSide.BOTH

    override fun supports(channelCount: Int): Boolean = channelCount == 2

    override fun configure(sampleRate: Int, channelCount: Int) = Unit

    override fun process(samples: ShortArray, length: Int) = keepSide(samples, length, side)

    override fun restart() = Unit

    companion object {
        /** [samples] 的前 [length] 个是左右交错的采样。 */
        fun keepSide(samples: ShortArray, length: Int, side: StereoSide) {
            when (side) {
                StereoSide.BOTH -> Unit
                StereoSide.LEFT -> for (i in 0 until length - 1 step 2) samples[i + 1] = samples[i]
                StereoSide.RIGHT -> for (i in 0 until length - 1 step 2) samples[i] = samples[i + 1]
            }
        }
    }
}
