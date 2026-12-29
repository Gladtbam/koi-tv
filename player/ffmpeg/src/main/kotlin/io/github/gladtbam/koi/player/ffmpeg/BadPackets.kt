package io.github.gladtbam.koi.player.ffmpeg

/**
 * 解不出来的包跳过还是报错。文件坏了一小段时跳过去接着放；一直解不出来就报错，播放器换别的办法。
 */
internal class BadPackets {
    private var decodedAny = false
    private var inARow = 0

    fun onFrame() {
        decodedAny = true
        inARow = 0
    }

    /** 跳转后重新算。 */
    fun onFlush() {
        inARow = 0
    }

    /** 数据是坏的。返回 true 时不再试：播放器从关键帧开始送，好的片子不会连着这么多包都解不出来。 */
    fun onInvalidData(): Boolean = ++inARow >= MAX_IN_A_ROW

    /**
     * FFmpeg 报了别的错，返回 true 时不再试。一帧都没解出来过，多半是解不了这种视频，马上报错；
     * 已经放了一阵的，多半也是数据坏了：有的解码器碰到坏数据给的是别的错误码。
     */
    fun onOtherError(): Boolean = !decodedAny || onInvalidData()

    companion object {
        const val MAX_IN_A_ROW = 240
    }
}
