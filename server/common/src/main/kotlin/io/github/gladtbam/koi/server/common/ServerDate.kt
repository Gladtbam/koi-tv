package io.github.gladtbam.koi.server.common

import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * 把服务器给的时刻换算成这台电视的时钟，才能和电视上记的时刻比先后：便宜盒子的时钟常常不准。
 * [dateHeader] 是同一个回应的 Date 头，也就是服务器的时钟现在几点；没有或看不懂时当作两边一样准。
 */
fun Instant.onLocalClock(dateHeader: String?, now: Instant = Instant.now()): Instant {
    val serverNow = try {
        dateHeader?.let { DateTimeFormatter.RFC_1123_DATE_TIME.parse(it, Instant::from) }
    } catch (_: DateTimeException) {
        null
    }
    return if (serverNow == null) this else this + Duration.between(serverNow, now)
}
