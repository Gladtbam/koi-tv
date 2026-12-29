package io.github.gladtbam.koi.player.engine

private const val MINUS_3_DB = 0.70710677f

/**
 * 把多声道混成立体声（[outputChannels] 为 2）或 5.1（为 6），一个声道也不丢。
 *
 * 平时不用它：设备输出不了那么多声道时，系统会自己混。设备报告的声道比实际能输出的多时系统不会混，
 * 多出来的声道直接没了声音，在设置里限制了声道数才由 Koi 先混好。
 *
 * 混成立体声时中置、低音和环绕各压低 3 dB 分到左右，再整体减半，免得叠在一起超过满幅；还超过的由 [softClip] 压住。
 * 处理 16 位 PCM，播放线程上用。
 */
internal class ChannelDownmixer(private val outputChannels: Int) {
    private var inputChannels = 0

    /** 一行是一个输出声道，里面是每个输入声道乘的倍数。 */
    private var matrix = emptyArray<FloatArray>()
    private var frame = FloatArray(0)

    /** 声道本来就不多于 [outputChannels] 的不用混。 */
    fun supports(channelCount: Int): Boolean = channelCount > outputChannels && channelCount in LAYOUTS

    fun configure(channelCount: Int) {
        val layout = LAYOUTS.getValue(channelCount)
        inputChannels = channelCount
        frame = FloatArray(channelCount)
        matrix = if (outputChannels == STEREO) {
            arrayOf(
                FloatArray(channelCount) { layout[it].left * STEREO_GAIN },
                FloatArray(channelCount) { layout[it].right * STEREO_GAIN },
            )
        } else {
            // 前四个声道照旧，其余的都归到左右环绕
            Array(outputChannels) { output ->
                FloatArray(channelCount) { input ->
                    when {
                        output < FRONT_CHANNELS -> if (input == output) 1f else 0f
                        input < FRONT_CHANNELS -> 0f
                        else -> surroundGain(layout[input], left = output == FRONT_CHANNELS)
                    }
                }
            }
        }
    }

    /** 处理 [samples] 的前 [length] 个采样（各声道交错排列），结果从头写回 [samples]，每帧 [outputChannels] 个。 */
    fun process(samples: ShortArray, length: Int) {
        for (index in 0 until length / inputChannels) {
            val from = index * inputChannels
            for (c in 0 until inputChannels) frame[c] = samples[from + c].toFloat()
            // 输出的声道更少，写的位置不会超过已经读完的
            val to = index * outputChannels
            for (c in 0 until outputChannels) {
                val gains = matrix[c]
                var sum = 0f
                for (i in 0 until inputChannels) sum += frame[i] * gains[i]
                samples[to + c] = softClip(sum)
            }
        }
    }

    /** 一个声道混成立体声时，左右各分多少。 */
    private enum class Channel(val left: Float, val right: Float) {
        FRONT_LEFT(1f, 0f),
        FRONT_RIGHT(0f, 1f),
        CENTER(MINUS_3_DB, MINUS_3_DB),
        LFE(MINUS_3_DB, MINUS_3_DB),

        /** 5.1 里仅有的一对环绕。 */
        SURROUND_LEFT(MINUS_3_DB, 0f),
        SURROUND_RIGHT(0f, MINUS_3_DB),

        /** 7.1 里两对环绕中的一对：先压低 3 dB 并成一对，再和上面一样分。 */
        PAIRED_LEFT(0.5f, 0f),
        PAIRED_RIGHT(0f, 0.5f),

        /** 6.1 的后中置：压低 3 dB 分给左右环绕。 */
        BACK_CENTER(0.5f, 0.5f),
    }

    private companion object {
        const val STEREO = 2

        /** 左前、右前、中置、低音。 */
        const val FRONT_CHANNELS = 4
        const val STEREO_GAIN = 0.5f

        /** 混成 5.1 时归到环绕的倍数：立体声里的那一份，去掉环绕自己压低的 3 dB。 */
        fun surroundGain(channel: Channel, left: Boolean): Float =
            (if (left) channel.left else channel.right) / MINUS_3_DB

        /**
         * 各种声道数的排列。声音大多由 FFmpeg 解码，按它的顺序；和 Android 的只差 6.1（后中置和左右环绕的先后不同）。
         * 四声道按左右前、左右后算，和 Android 一样。
         */
        val LAYOUTS: Map<Int, List<Channel>> = run {
            val stereo = listOf(Channel.FRONT_LEFT, Channel.FRONT_RIGHT)
            val front = stereo + Channel.CENTER
            val frontWithLfe = front + Channel.LFE
            val surround = listOf(Channel.SURROUND_LEFT, Channel.SURROUND_RIGHT)
            val pair = listOf(Channel.PAIRED_LEFT, Channel.PAIRED_RIGHT)
            mapOf(
                3 to front,
                4 to stereo + surround,
                5 to front + surround,
                6 to frontWithLfe + surround,
                7 to frontWithLfe + Channel.BACK_CENTER + surround,
                8 to frontWithLfe + pair + pair,
            )
        }
    }
}

/** 把 [ChannelDownmixer] 接进 Media3 的音频输出，声道多于 [maxChannels] 的才经过它。 */
internal class DownmixAudioProcessor(private val maxChannels: Int) : Pcm16AudioProcessor() {
    private val mixer = ChannelDownmixer(maxChannels)

    override fun supports(channelCount: Int): Boolean = mixer.supports(channelCount)

    override fun outputChannels(channelCount: Int): Int = maxChannels

    override fun configure(sampleRate: Int, channelCount: Int) = mixer.configure(channelCount)

    override fun process(samples: ShortArray, length: Int) = mixer.process(samples, length)

    // 每一帧单独算，没有留着的状态
    override fun restart() = Unit
}
