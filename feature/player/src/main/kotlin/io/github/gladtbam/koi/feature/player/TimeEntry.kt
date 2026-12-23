package io.github.gladtbam.koi.feature.player

/**
 * 输入要跳到的时间。只按数字，不用输冒号：从右往左依次是秒、分、小时，按 1 2 3 4 5 就是 1:23:45。
 * 已输入的存成一串数字，开头的 0 不影响结果，不存。
 */
internal object TimeEntry {

    /** 最多到 99:59:59。 */
    private const val MAX_DIGITS = 6

    fun add(typed: String, digit: Int): String =
        if (typed.length >= MAX_DIGITS) typed else (typed + digit).trimStart('0')

    fun delete(typed: String): String = typed.dropLast(1)

    /** 显示成“0:05:30”，没输入的位是 0。 */
    fun text(typed: String): String {
        val digits = typed.padStart(5, '0')
        return "${digits.dropLast(4)}:${digits.takeLast(4).take(2)}:${digits.takeLast(2)}"
    }

    /** 分和秒超过 59 也照算：90 是 1 分 30 秒。 */
    fun millis(typed: String): Long {
        val number = typed.ifEmpty { "0" }.toLong()
        val hours = number / 10_000
        val minutes = number / 100 % 100
        val seconds = number % 100
        return (hours * 3_600 + minutes * 60 + seconds) * 1_000
    }
}
