package io.github.gladtbam.koi.core.testing

import java.util.Base64
import kotlin.random.Random

/** 把正常的数据改坏：截断、改字节、挖掉或重复一段、把数字换成很大的或负的。种子相同时每次改得一样，出了错能重来。 */
class Mangler(seed: Int) {
    private val random = Random(seed)

    fun mangle(sample: ByteArray): ByteArray {
        var bytes = sample
        repeat(1 + random.nextInt(MAX_CHANGES)) { bytes = change(bytes) }
        return bytes
    }

    private fun change(bytes: ByteArray): ByteArray {
        if (bytes.isEmpty()) return random.nextBytes(8)
        val at = random.nextInt(bytes.size)
        val end = at + 1 + random.nextInt(minOf(MAX_SPAN, bytes.size - at))
        val before = bytes.copyOf(at)
        val after = bytes.copyOfRange(end, bytes.size)
        return when (random.nextInt(9)) {
            0 -> before
            1 -> bytes.copyOf().also { it[at] = (it[at].toInt() xor (1 shl random.nextInt(8))).toByte() }
            2 -> bytes.copyOf().also { it[at] = random.nextInt().toByte() }
            // 二进制格式里的长度、个数多半会变成最大或者 0
            3 -> bytes.copyOf().also { it.fill(if (random.nextBoolean()) -1 else 0, at, end) }
            4 -> before + after
            5 -> {
                val piece = bytes.copyOfRange(at, end)
                (0..random.nextInt(MAX_REPEATS)).fold(before) { result, _ -> result + piece } + bytes.copyOfRange(
                    at,
                    bytes.size,
                )
            }
            6 -> before + ODD_TEXTS.random(random).toByteArray() + bytes.copyOfRange(at, bytes.size)
            7 -> before + random.nextBytes(end - at) + after
            else -> withOddNumber(bytes, at)
        }
    }

    /** 从 [from] 往后找到的第一个数字换成别的；后面没有数字时原样返回。 */
    private fun withOddNumber(bytes: ByteArray, from: Int): ByteArray {
        val start = (from until bytes.size).firstOrNull { bytes[it].isDigit() } ?: return bytes
        val end = (start until bytes.size).firstOrNull { !bytes[it].isDigit() } ?: bytes.size
        return bytes.copyOf(start) + ODD_NUMBERS.random(random).toByteArray() + bytes.copyOfRange(end, bytes.size)
    }

    private fun Byte.isDigit() = this in '0'.code.toByte()..'9'.code.toByte()

    private companion object {
        const val MAX_CHANGES = 4
        const val MAX_SPAN = 48
        const val MAX_REPEATS = 24
        val ODD_NUMBERS = listOf(
            "0", "-1", "-0", "1e999", "NaN", "2147483647", "2147483648", "-2147483649", "4294967296",
            "9223372036854775807",
            "9223372036854775808", "99999999999999999999999999", "0.0000001", "٣",
        )
        val ODD_TEXTS = listOf(
            "\u0000", "\r\n", "\n\n", "%", "%zz", "&", "&#x110000;", "&#0;", "<", "]]>", "<![CDATA[", "\"", "\\", "'",
            ":", ";", "=", "{", "[", "\uFEFF", "😀",
            "null", "-->", "..", "/", "://", "\\u0000", "{\\", "}",
        )
    }
}

/**
 * [samples] 里的每一份各改坏 [rounds] 次交给 [check]，正常的也交一次。[check] 抛出异常，或者处理一份用了超过 [slowMillis] 毫秒时失败，
 * 失败信息里有那一份的内容。真的卡死时要靠测试自己的 timeout。
 */
fun checkMangled(samples: List<ByteArray>, rounds: Int = 2_000, slowMillis: Long = 2_000, check: (ByteArray) -> Unit) {
    for ((number, sample) in samples.withIndex()) {
        val mangler = Mangler(number)
        for (round in 0..rounds) {
            val bytes = if (round == 0) sample else mangler.mangle(sample)
            val started = System.nanoTime()
            try {
                check(bytes)
            } catch (e: Throwable) {
                throw AssertionError("第 $number 份的第 $round 次：${describe(bytes)}", e)
            }
            val millis = (System.nanoTime() - started) / 1_000_000
            if (millis > slowMillis) throw AssertionError("第 $number 份的第 $round 次用了 $millis 毫秒：${describe(bytes)}")
        }
    }
}

private fun describe(bytes: ByteArray): String =
    Base64.getEncoder().encodeToString(bytes.copyOf(minOf(bytes.size, 6_000)))
