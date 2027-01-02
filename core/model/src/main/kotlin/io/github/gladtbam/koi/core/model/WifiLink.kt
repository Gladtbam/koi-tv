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

    /** 网速不够时可以怎么办；看不出是 Wi-Fi 的问题时为 null。 */
    val advice: WifiAdvice?
        get() = when {
            signal == WifiSignal.WEAK -> WifiAdvice.GET_CLOSER
            band == WifiBand.GHZ_2_4 -> WifiAdvice.USE_5_GHZ
            else -> null
        }

    companion object {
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
