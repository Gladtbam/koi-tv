package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import java.time.DayOfWeek
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class WeeklyScheduleTest {

    /** 星期二。 */
    private val today = LocalDate.of(2026, 12, 22)

    /** [series] 在 [daysAgo] 天前各播了一集，最早的是第 1 集。 */
    private fun aired(series: String, vararg daysAgo: Int, season: Int = 1) =
        daysAgo.sortedDescending().mapIndexed { index, days ->
            val episode = MediaItem(
                "$series-${index + 1}",
                MediaType.EPISODE,
                "TBA",
                seriesId = series,
                seasonNumber = season,
                episodeNumber = index + 1,
            )
            UpcomingEpisode(episode, today.minusDays(days.toLong()), available = true)
        }

    private fun schedule(vararg episodes: List<UpcomingEpisode>): Map<DayOfWeek, List<String>> {
        val all = episodes.flatMap { it }
        val ongoing = all.mapNotNull { it.item.seriesId }.distinct().map { item(it, MediaType.SERIES) }
        return weeklySchedule(all, ongoing, today).associate { day -> day.day to day.series.map { it.newest.item.id } }
    }

    @Test
    fun `从今天排起，没有更新的那几天不列，写最新的一集`() {
        val days = schedule(aired("星期一", 1, 8, 15), aired("星期四", 5, 12), aired("星期二", 0, 7))
        assertEquals(listOf(TUESDAY, THURSDAY, MONDAY), days.keys.toList())
        assertEquals(listOf("星期二-2"), days[TUESDAY])
        assertEquals(listOf("星期一-3"), days[MONDAY])
    }

    @Test
    fun `同一天的，这一周已经更新了的在前，其余照原来的顺序`() {
        assertEquals(
            listOf("丙-2", "甲-2", "乙-2"),
            schedule(aired("甲", 7, 14), aired("乙", 7, 14), aired("丙", 0, 7))[TUESDAY],
        )
    }

    @Test
    fun `停了三个多星期、没在连载、只有特别篇的不列`() {
        assertEquals(emptyMap<DayOfWeek, List<String>>(), schedule(aired("停了", 22, 29)))
        assertEquals(setOf(TUESDAY), schedule(aired("停一两周", 21, 28)).keys)
        assertEquals(emptyMap<DayOfWeek, List<String>>(), schedule(aired("特别篇", 1, 8, season = 0)))
        assertEquals(emptyList<WeeklyDay>(), weeklySchedule(aired("完结了", 1, 8), emptyList(), today))
    }

    @Test
    fun `偶尔有一集提前或推迟不算，改了播出日的只算新的那天`() {
        // 星期二播的，上个星期提前到星期天
        assertEquals(setOf(TUESDAY), schedule(aired("提前", 0, 9, 14, 21)).keys)
        // 最新的一集推迟了一天，还列在原来的星期一
        assertEquals(setOf(MONDAY), schedule(aired("推迟", 0, 8, 15, 22)).keys)
        // 从星期五改到了星期二
        assertEquals(setOf(TUESDAY), schedule(aired("改期", 0, 7, 18, 25)).keys)
    }

    @Test
    fun `一星期播几天的每天都列`() {
        assertEquals(setOf(MONDAY, FRIDAY), schedule(aired("两天", 1, 4, 8, 11)).keys)
        assertEquals(
            setOf(TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY, MONDAY),
            schedule(aired("每天", *IntArray(20) { it })).keys,
        )
    }

    @Test
    fun `刚开播、一次放出几集的，就是最新一集的那天`() {
        assertEquals(mapOf(SUNDAY to listOf("开播-1")), schedule(aired("开播", 2)))
        val batch = aired("一次放完", 3, 3, 3)
        assertEquals(mapOf(SATURDAY to listOf("一次放完-3")), schedule(batch))
        // 服务器给的顺序不定，同一天的取集号最大的
        assertEquals(mapOf(SATURDAY to listOf("一次放完-3")), schedule(batch.reversed()))
    }
}
