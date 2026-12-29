package io.github.gladtbam.koi.core.designsystem.image

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.withSign

/**
 * BlurHash 解码：把服务器给的二三十个字符还原成一张很小的模糊图，在图片加载出来之前占位。
 *
 * 算法见 https://github.com/woltapp/blurhash 。
 */
object BlurHash {

    private const val CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz#$%*+,-.:;=?@[]^_{|}~"

    /**
     * 解码成 [width] × [height] 的像素，按行排列，每个像素是不透明的 ARGB。
     * 字符串格式不对时返回 null。
     */
    fun decode(hash: String, width: Int, height: Int, punch: Float = 1f): IntArray? {
        require(width > 0 && height > 0) { "尺寸必须大于 0" }
        if (hash.length < 6) return null
        val sizeFlag = decode83(hash, 0, 1) ?: return null
        val componentsY = sizeFlag / 9 + 1
        val componentsX = sizeFlag % 9 + 1
        if (hash.length != 4 + 2 * componentsX * componentsY) return null

        val quantisedMaxAc = decode83(hash, 1, 2) ?: return null
        val maxAc = (quantisedMaxAc + 1) / 166f * punch
        val colors = Array(componentsX * componentsY) { i ->
            if (i == 0) {
                decodeDc(decode83(hash, 2, 6) ?: return null)
            } else {
                decodeAc(decode83(hash, 4 + i * 2, 6 + i * 2) ?: return null, maxAc)
            }
        }

        // 余弦值只和坐标、分量序号有关，先算好，避免在像素循环里重复计算
        val cosX =
            FloatArray(width * componentsX) { cos(PI * (it / componentsX) * (it % componentsX) / width).toFloat() }
        val cosY =
            FloatArray(height * componentsY) { cos(PI * (it / componentsY) * (it % componentsY) / height).toFloat() }

        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var r = 0f
                var g = 0f
                var b = 0f
                for (j in 0 until componentsY) {
                    val basisY = cosY[y * componentsY + j]
                    for (i in 0 until componentsX) {
                        val basis = cosX[x * componentsX + i] * basisY
                        val color = colors[i + j * componentsX]
                        r += color[0] * basis
                        g += color[1] * basis
                        b += color[2] * basis
                    }
                }
                pixels[y * width + x] =
                    (0xFF shl 24) or (linearToSrgb(r) shl 16) or (linearToSrgb(g) shl 8) or linearToSrgb(b)
            }
        }
        return pixels
    }

    private fun decode83(hash: String, from: Int, to: Int): Int? {
        var value = 0
        for (index in from until to) {
            val digit = CHARS.indexOf(hash[index])
            if (digit < 0) return null
            value = value * 83 + digit
        }
        return value
    }

    private fun decodeDc(value: Int): FloatArray = floatArrayOf(
        srgbToLinear(value shr 16),
        srgbToLinear((value shr 8) and 0xFF),
        srgbToLinear(value and 0xFF),
    )

    private fun decodeAc(value: Int, maxAc: Float): FloatArray = floatArrayOf(
        signedSquare((value / (19 * 19) - 9) / 9f) * maxAc,
        signedSquare((value / 19 % 19 - 9) / 9f) * maxAc,
        signedSquare((value % 19 - 9) / 9f) * maxAc,
    )

    private fun signedSquare(value: Float): Float = (value * value).withSign(value)

    private fun srgbToLinear(value: Int): Float {
        val v = value / 255f
        return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    }

    private fun linearToSrgb(value: Float): Int {
        val v = value.coerceIn(0f, 1f)
        val srgb = if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1 / 2.4f) - 0.055f
        return (srgb * 255 + 0.5f).toInt().coerceIn(0, 255)
    }
}
