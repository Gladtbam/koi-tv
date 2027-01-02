package io.github.gladtbam.koi.core.model

/** 电视现在连着的 Wi-Fi，不知道的为 null。不含网络名称。 */
data class WifiLink(
    /** 信号强度，dBm，负数，越接近 0 越强。 */
    val signalDbm: Int?,
    val band: WifiBand?,
    /** 和路由器商定的速率，每秒兆比特。实际网速一般不到它的一半。 */
    val megabitsPerSecond: Int?,
) {
    val signal: WifiSignal? = signalDbm?.let(WifiSignal::of)

    /** 网速只有每秒 [bitsPerSecond] 比特、不够用时可以怎么办，没量出来时传 null。看不出是 Wi-Fi 的问题时为 null。 */
    fun advice(bitsPerSecond: Long?): WifiAdvice? = when {
        signal == WifiSignal.WEAK -> WifiAdvice.GET_CLOSER
        band == WifiBand.GHZ_2_4 && bitsPerSecond != null && isLimit(bitsPerSecond) -> WifiAdvice.USE_5_GHZ
        else -> null
    }

    /** 实际网速离 Wi-Fi 能跑到的不远。差得远时慢在别处，比如外网的线路，换频段没有用。 */
    private fun isLimit(bitsPerSecond: Long): Boolean =
        megabitsPerSecond == null || bitsPerSecond * LIMIT_SHARE >= megabitsPerSecond * 1_000_000L

    companion object {
        /** 实际网速最多大约是速率的一半，到了四分之一就算离得不远。 */
        private const val LIMIT_SHARE = 4

        /** 系统给的几个数，不知道时系统各有各的写法。 */
        fun of(signalDbm: Int, frequencyMhz: Int, receiveMbps: Int, linkMbps: Int) = WifiLink(
            signalDbm = signalDbm.takeIf { it in -126..-1 },
            band = WifiBand.of(frequencyMhz),
            megabitsPerSecond = receiveMbps.takeIf { it > 0 } ?: linkMbps.takeIf { it > 0 },
        )
    }
}

enum class WifiBand(val label: String) {
    GHZ_2_4("2.4 GHz"),
    GHZ_5("5 GHz"),
    GHZ_6("6 GHz"),
    ;

    companion object {
        fun of(frequencyMhz: Int): WifiBand? = when (frequencyMhz) {
            in 2_400..2_500 -> GHZ_2_4
            in 4_900..5_924 -> GHZ_5
            in 5_925..7_125 -> GHZ_6
            else -> null
        }
    }
}

enum class WifiSignal {
    STRONG,
    FAIR,

    /** 弱到播放视频容易卡。 */
    WEAK,
    ;

    companion object {
        fun of(dbm: Int): WifiSignal = when {
            dbm >= -60 -> STRONG
            dbm >= -70 -> FAIR
            else -> WEAK
        }
    }
}

enum class WifiAdvice { GET_CLOSER, USE_5_GHZ }
