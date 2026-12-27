package io.github.gladtbam.koi.core.model

/** 同一个账号正在别的设备上看的一部：手机、网页，或者另一台电视。 */
data class PlayingElsewhere(
    /** 服务器给那台设备的会话的编号，用来让它停下。 */
    val sessionId: String,
    /** 设备自己报的名字，比如“Pixel 9”“Chrome”。 */
    val deviceName: String,
    val itemId: String,
    val positionMillis: Long,
    /** 那台设备能被遥控，Koi 接着播时可以让它停下。 */
    val canStop: Boolean,
    val isPaused: Boolean = false,
)
