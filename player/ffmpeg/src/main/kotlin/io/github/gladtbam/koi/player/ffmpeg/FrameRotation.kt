package io.github.gladtbam.koi.player.ffmpeg

/** 容器里写着要转过来显示的画面（手机竖着拍的），MediaCodec 会自己转，FFmpeg 解出来的要在画的时候转。 */
internal object FrameRotation {

    /** 顺时针转 [degrees] 度后宽和高对调。 */
    fun isSideways(degrees: Int): Boolean = degrees == 90 || degrees == 270

    /**
     * 画面上的一点该取原图的哪里：两边都以正中间为原点、y 向下，乘上这个矩阵。按列排，给 `glUniformMatrix2fv` 用。
     * 不认得的角度不转。
     */
    fun matrix(degrees: Int): FloatArray = when (degrees) {
        90 -> floatArrayOf(0f, -1f, 1f, 0f)
        180 -> floatArrayOf(-1f, 0f, 0f, -1f)
        270 -> floatArrayOf(0f, 1f, -1f, 0f)
        else -> floatArrayOf(1f, 0f, 0f, 1f)
    }
}
