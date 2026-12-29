package io.github.gladtbam.koi.core.data.dlna

import java.util.Locale

/** UPnP 里的时间，`时:分:秒`，秒后面可以有小数。 */
internal object UpnpTime {
    private const val MAX_HOURS = 10_000L

    /** 小时至少写两位：不少应用按 `HH:MM:SS` 拆。 */
    fun format(millis: Long): String {
        val seconds = millis.coerceAtLeast(0) / 1000
        return String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    }

    /**
     * 毫秒；认不出时返回 null。规范只有 `H:MM:SS[.F]` 和 `H:MM:SS[.F0/F1]`，有的应用只写 `MM:SS` 或者秒数，也认。
     */
    fun parse(text: String): Long? {
        val parts = text.trim().split(':')
        if (parts.size > 3) return null
        val seconds = parseSeconds(parts.last()) ?: return null
        val minutes = if (parts.size >= 2) parseWhole(parts[parts.size - 2]) ?: return null else 0
        val hours = if (parts.size == 3) parseWhole(parts[0]) ?: return null else 0
        if (hours > MAX_HOURS || (parts.size == 3 && minutes >= 60) ||
            (parts.size > 1 && seconds >= 60_000)
        ) {
            return null
        }
        return hours * 3_600_000 + minutes * 60_000 + seconds
    }

    private fun parseWhole(text: String): Long? =
        text.takeIf { it.length in 1..7 && it.all(Char::isAsciiDigit) }?.toLong()

    /** 秒，换成毫秒。小数只取前三位。 */
    private fun parseSeconds(text: String): Long? {
        val whole = parseWhole(text.substringBefore('.')) ?: return null
        val fraction = text.substringAfter('.', "").ifEmpty { return whole * 1000 }
        val millis = if ('/' in fraction) {
            val top = parseWhole(fraction.substringBefore('/')) ?: return null
            val bottom = parseWhole(fraction.substringAfter('/')) ?: return null
            if (bottom == 0L || top >= bottom) return null
            top * 1000 / bottom
        } else {
            if (!fraction.all(Char::isAsciiDigit)) return null
            fraction.take(3).padEnd(3, '0').toLong()
        }
        return whole * 1000 + millis
    }
}

private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'
