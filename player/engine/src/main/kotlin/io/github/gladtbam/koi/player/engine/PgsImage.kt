package io.github.gladtbam.koi.player.engine

/** PGS 里要显示的一张图片：放在 [planeWidth]×[planeHeight] 的画布的哪里，[pixels] 是每个点的颜色，没有预乘透明度。 */
internal class PgsImage(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val planeWidth: Int,
    val planeHeight: Int,
    val pixels: IntArray,
)
