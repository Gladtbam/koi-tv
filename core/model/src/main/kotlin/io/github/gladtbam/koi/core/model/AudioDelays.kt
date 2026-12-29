package io.github.gladtbam.koi.core.model

/** 声音从哪一类设备出来。名字写进设置文件，不能改。 */
enum class SoundOutputKind {
    /** 电视自己的喇叭。 */
    SPEAKER,

    /** 盒子接电视或功放。 */
    HDMI,

    /** 电视的 HDMI ARC 或 eARC 口接的回音壁、功放。 */
    ARC,
    BLUETOOTH,
    USB,

    /** 耳机孔、模拟音频口。 */
    WIRED,

    /** 光纤、同轴。 */
    DIGITAL,

    /** 不认识的，以及还没出过声音、不知道是哪个的时候。 */
    OTHER,
}

/** 声音正从哪个设备出来。[name] 是设备自己的名字，只有蓝牙和 USB 设备有：它们会换着用，同一类里也要分开记。 */
data class SoundOutput(val kind: SoundOutputKind, val name: String? = null) {
    /** 记设置时用的键。 */
    val key: String = if (name == null) kind.name else "${kind.name}:$name"

    companion object {
        val UNKNOWN = SoundOutput(SoundOutputKind.OTHER)
    }
}

/**
 * 音画同步：声音相对画面的延迟，正数让声音晚出现。蓝牙音箱、回音壁、电视喇叭的延迟各不相同，
 * 所以按输出设备各记各的（[byOutput]，键是 [SoundOutput.key]）。
 */
data class AudioDelays(
    val byOutput: Map<String, Long> = emptyMap(),
    /** 没单独调过的设备用的值。只有从前不分设备时调过的才不是 0。 */
    val otherwise: Long = 0,
) {
    fun of(output: SoundOutput): Long = byOutput[output.key] ?: otherwise

    /** 换上 [changed]，键是 [SoundOutput.key]。和没调过一样的不用留着。 */
    fun with(changed: Map<String, Long>): AudioDelays =
        copy(byOutput = (byOutput + changed).filterValues { it != otherwise })

    /** 限制在能调的范围里，导入别处来的设置时用。 */
    fun coerced(): AudioDelays = AudioDelays(byOutput.mapValues { inRange(it.value) }, inRange(otherwise))

    companion object {
        /** 最多前后各调这么多，再大就不是设备的延迟了。 */
        const val MAX_MILLIS = 1_000L

        fun inRange(millis: Long): Long = millis.coerceIn(-MAX_MILLIS, MAX_MILLIS)
    }
}
