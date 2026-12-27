package io.github.gladtbam.koi.core.model

import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.serialization.Serializable

private const val EARLY_DAYS = 10L

/** 剧集首播的季度，和年份一起筛选。 */
@Serializable
enum class PremiereQuarter(val firstMonth: Int) {
    WINTER(1),
    SPRING(4),
    SUMMER(7),
    AUTUMN(10),
    ;

    /**
     * [year] 年这个季度首播的日期范围，两头都算，写成服务器认的时间。
     * 新一季常常提前几天开播，所以从季度开始前 [EARLY_DAYS] 天算起，到下一季度的范围之前为止，相邻两季不重叠。
     */
    fun premiereDates(year: Int): Pair<String, String> {
        val start = LocalDate.of(year, firstMonth, 1)
        val from = start.minusDays(EARLY_DAYS).atStartOfDay()
        val until = start.plusMonths(3).minusDays(EARLY_DAYS).atStartOfDay().minusSeconds(1)
        return from.toInstant(ZoneOffset.UTC).toString() to until.toInstant(ZoneOffset.UTC).toString()
    }
}
